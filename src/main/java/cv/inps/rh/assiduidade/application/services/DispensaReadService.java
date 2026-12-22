package cv.inps.rh.assiduidade.application.services;

import cv.inps.rh.shared.application.services.DirecaoSiglaService;
import cv.inps.rh.assiduidade.application.dto.DispensaListDTO;
import cv.inps.rh.assiduidade.application.dto.DispensaReqDTO;
import cv.inps.rh.assiduidade.application.dto.WrapperListaDispensaDTO;
import cv.inps.rh.assiduidade.application.queries.GetDispensaByPedidoIdQuery;
import cv.inps.rh.assiduidade.application.queries.GetDispensaQuery;
import cv.inps.rh.assiduidade.application.queries.GetListaDispensaQuery;
import cv.inps.rh.shared.util.ValidationUtil;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.TableName;
import cv.inps.rh.shared.application.dto.AnexoReqDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.DispensaEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DispensaEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.DocumentoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.ResponsavelEntityRepository;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.PageMapper;
import cv.inps.rh.shared.util.TimeUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DispensaReadService {

  private final DispensaEntityRepository dispensaRepository;
  private final DocumentoEntityRepository documentoEntityRepository;
  private final ResponsavelEntityRepository responsavelEntityRepository;
  private final DispensaHorasService dispensaHorasService;

  @Transactional(readOnly = true)
  public WrapperListaDispensaDTO getListaDispensa(GetListaDispensaQuery query) {
    int pageNumber = StringUtils.hasText(query.getPageNumber()) ? Integer.parseInt(query.getPageNumber()) : 0;
    int pageSize = StringUtils.hasText(query.getPageSize()) ? Integer.parseInt(query.getPageSize()) : 20;

    Specification<DispensaEntity> spec = buildSpec(query);

    Pageable pageable = PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "dataInicio"));
    Page<DispensaEntity> page = dispensaRepository.findAll(spec, pageable);

    var content = page.getContent().stream()
        .map(this::toDTO)
        .toList();

    var wrapper = new WrapperListaDispensaDTO();
    PageMapper.fillPagination(page, wrapper);
    wrapper.setContent(content);
    return wrapper;
  }

  private Specification<DispensaEntity> buildSpec(GetListaDispensaQuery query) {
    return (root, cq, cb) -> {
      var predicates = new java.util.ArrayList<Predicate>();

      if (StringUtils.hasText(query.getColaborador())) {
        predicates.add(
            cb.like(
                cb.lower(root.get("pedidoId").get("funId").get("nome")),
                "%" + query.getColaborador().toLowerCase() + "%"));
      }

      if (StringUtils.hasText(query.getFuncionarioUuid())) {
        try {
          var funcUuid = UUID.fromString(query.getFuncionarioUuid());
          predicates.add(cb.equal(root.get("pedidoId").get("funId").get("uuid"), funcUuid));
        } catch (IllegalArgumentException ignored) {
          // Ignore invalid UUIDs
        }
      }

      if (StringUtils.hasText(query.getDataInicio())) {
        var di = DateFormatter.stringToLocalDate(query.getDataInicio());
        if (di != null) {
          predicates.add(cb.greaterThanOrEqualTo(root.get("dataInicio"), di));
        }
      }
      if (StringUtils.hasText(query.getDataFim())) {
        var df = DateFormatter.stringToLocalDate(query.getDataFim());
        if (df != null) {
          predicates.add(cb.lessThanOrEqualTo(
              cb.coalesce(root.get("dataFim"), root.get("dataInicio")), df));
        }
      }

      if (StringUtils.hasText(query.getEstado())) {
        try {
          var estado = Estado.valueOf(query.getEstado());
          predicates.add(cb.equal(root.get("estado"), estado));
        } catch (IllegalArgumentException ignored) {
        }
      } else {
        // Sem filtro de estado, as eliminadas não aparecem.
        predicates.add(cb.notEqual(root.get("estado"), Estado.E));
      }

      if (query.getDirecao() != null) {
        predicates.add(cb.equal(root.get("tiprelId").get("mobId").get("instidId").get("id"), query.getDirecao()));
      }
      if (query.getSeccao() != null) {
        predicates.add(cb.equal(root.get("tiprelId").get("mobId").get("secaoId").get("id"), query.getSeccao()));
      }
      if (query.getIlha() != null) {
        predicates.add(
            cb.equal(root.get("tiprelId").get("mobId").get("localTrabId").get("ilhaId").get("id"), query.getIlha()));
      }

      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  /**
   * Hora Direito (spec 20/10, Lista Pedido Dispensa): SUM(RH_T_DISPENSA.TOTAL_HORA). A spec não diz
   * o período; conta-se o mês da dispensa, que é o período do direito, e só as dispensas vivas
   * (pendentes e aprovadas) — rejeitadas e eliminadas não contam. Decidido a 21/10/2026 (AS-009).
   */
  private String horasDireitoNoMes(DispensaEntity e) {
    var fun = e.getTiprelId() != null ? e.getTiprelId().getFunId() : null;
    if (fun == null || e.getDataInicio() == null)
      return null;
    var inicioMes = e.getDataInicio().withDayOfMonth(1);
    var fimMes = e.getDataInicio().withDayOfMonth(e.getDataInicio().lengthOfMonth());
    var minutos = dispensaRepository.somarTotalHoraNoPeriodo(
        fun.getId(), inicioMes, fimMes, List.of(Estado.P, Estado.A));
    return TimeUtils.formatMinutesToHHmm(minutos != null ? minutos.intValue() : 0);
  }

  private DispensaListDTO toDTO(DispensaEntity e) {
    var dto = new DispensaListDTO();
    dto.setId(e.getId());
    dto.setUuid(e.getUuid() != null ? e.getUuid().toString() : null);
    dto.setPedidoId(e.getPedidoId() != null ? e.getPedidoId().getId() : null);
    dto.setPedidoUuid(e.getPedidoId() != null ? e.getPedidoId().getUuid().toString() : null);
    var mob = e.getTiprelId() != null ? e.getTiprelId().getMobId() : null;
    var inst = mob != null ? mob.getInstidId() : null;
    dto.setDirecao(DirecaoSiglaService.siglaOuNome(inst));
    var fun = e.getTiprelId() != null ? e.getTiprelId().getFunId() : null;
    dto.setNomeColaborador(fun != null ? fun.getNome() : null);
    dto.setDirecaoId(inst != null ? inst.getId() : null);
    var contr = e.getTiprelId() != null ? e.getTiprelId().getContrVinculoId() : null;
    var vinculo = contr != null ? contr.getVinculoId() : null;
    dto.setVinculo(vinculo != null ? vinculo.getNome() : null);
    dto.setVinculoId(vinculo != null ? vinculo.getId() : null);
    var cargo = e.getTiprelId() != null ? e.getTiprelId().getCargoId() : null;
    dto.setCategoria(cargo != null ? cargo.getNome() : null);
    dto.setCategoriaId(cargo != null ? cargo.getId() : null);
    dto.setDataPedido(
        e.getPedidoId() != null ? DateFormatter.localDateTimeToLocalDateString(e.getPedidoId().getCreatedDate())
            : null);
    dto.setDataInicio(e.getDataInicio() != null ? DateFormatter.localDateToString(e.getDataInicio()) : null);
    dto.setDataFim(e.getDataFim() != null ? DateFormatter.localDateToString(e.getDataFim()) : null);
    var hi = e.getHoraInicio();
    var hf = e.getHoraFim();
    // As horas estão gravadas como INTERVAL ("0 4:0:0.0"): mostram-se em HH:mm.
    var hiFmt = StringUtils.hasText(hi) ? TimeUtils.intervalFormatToHHmm(hi) : "";
    var hfFmt = StringUtils.hasText(hf) ? TimeUtils.intervalFormatToHHmm(hf) : "";
    dto.setIntervaloHoras(
        hiFmt + (StringUtils.hasText(hiFmt) || StringUtils.hasText(hfFmt) ? " / " : "") + hfFmt);
    dto.setTotalHorasDireito(horasDireitoNoMes(e));
    // Spec 20/10: Total Horas solicitada = RH_T_DISPENSA.TOTAL_HORA, gravado em minutos — sai em
    // HH:mm como o intervalo (o QA via "240" para um pedido de 4h, AS-009).
    dto.setTotalHorasSolicitadas(TimeUtils.formatMinutesToHHmm(
        e.getTotalHora() != null ? e.getTotalHora() : TimeUtils.diffMinutes(hi, hf)));
    dto.setMotivoDispensa(StringUtils.hasText(e.getDescricaoMotivo()) ? e.getDescricaoMotivo() : e.getTipoDispensa());
    dto.setEstado(e.getEstado() != null ? e.getEstado().name() : null);
    dto.setEstadoDesc(e.getEstado() != null ? e.getEstado().getDescription() : null);
    return dto;
  }


  @Transactional(readOnly = true)
  public DispensaReqDTO getDispensa(GetDispensaQuery query) {
    if (query == null || !StringUtils.hasText(query.getDispensaId())) {
      return new DispensaReqDTO();
    }

    var e = dispensaRepository.findByUuid(
        ValidationUtil.parseUuid(query.getDispensaId(), "Identificador da dispensa"))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Dispensa nao encontrada",
            query.getDispensaId()));

    var dto = new DispensaReqDTO();
    dto.setColaborador(
        e.getPedidoId() != null && e.getPedidoId().getFunId() != null
            ? e.getPedidoId().getFunId().getUuid()
            : null);
    dto.setColaboradorNome(
        e.getPedidoId() != null && e.getPedidoId().getFunId() != null
            ? e.getPedidoId().getFunId().getNome()
            : null);
    dto.setDataInicio(e.getDataInicio());
    dto.setDataFim(e.getDataFim());
    dto.setHoraSaida(TimeUtils.intervalFormatToHHmm((e.getHoraInicio())));
    dto.setHoraEntrada(TimeUtils.intervalFormatToHHmm((e.getHoraFim())));
    var mins = TimeUtils.diffMinutes(e.getHoraInicio(), e.getHoraFim());
    dto.setTotalHoras(TimeUtils.formatMinutesToHHmm(mins));
    dto.setTipoMotivo(e.getTipoDispensa());
    dto.setMotivo(StringUtils.hasText(e.getDescricaoMotivo()) ? e.getDescricaoMotivo() : null);
    dto.setParecerResponsavel(e.getDecisaoResponsavel());

    if (e.getResponsavelId() != null) {
      responsavelEntityRepository.findById(e.getResponsavelId())
          .ifPresent(responsavel -> {
            dto.setResponsavel(responsavel.getFunId().getUuid());
            dto.setResponsavelNome(responsavel.getFunId().getNome());
          });
    }

    dto.setObservacaoResponsavel(e.getObsResponsavel());
    dto.setObservacaoRh(e.getObsRh());

    if (dto.getColaborador() != null && dto.getDataInicio() != null) {
      var inicioMes = dto.getDataInicio().withDayOfMonth(1);
      var fimMes = dto.getDataInicio().withDayOfMonth(dto.getDataInicio().lengthOfMonth());
      // Mesma regra do saldo (DispensaHorasService): só as aprovadas contam como usadas.
      var listaMes = dispensaRepository.findAllByPedidoId_FunId_UuidAndDataInicioBetweenAndEstado(
          dto.getColaborador(), inicioMes, fimMes, Estado.A);
      int totalMin = 0;
      for (var d : listaMes) {
        var minsItem = TimeUtils.diffMinutes(d.getHoraInicio(), d.getHoraFim());
        totalMin += minsItem;
      }
      dto.setHorasUsadasMes(TimeUtils.formatMinutesToHHmm(totalMin));
      // "Horas disponíveis" da spec = T_DISPENSA menos as horas usadas no mês, ou seja o
      // horasRestantes do GET dispensa/saldo, sem contar a própria dispensa (QA RG-008).
      dto.setHorasDisponiveis(dispensaHorasService
          .getHorasStatus(dto.getColaborador(), dto.getDataInicio(), e.getId()).getHorasRestantes());
    }

    var documentos = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DISPENSA.name(), e.getUuid());

    if (!CollectionUtils.isEmpty(documentos)) {
      dto.setDocumentos(documentos.stream().map(d -> {
        var anexo = new AnexoReqDTO();
        anexo.setId(d.getId() != null ? d.getId() : null);
        anexo.setTipoDocumentoId(d.getTpDocumentoId() != null ? d.getTpDocumentoId().getId() : null);
        anexo.setDocumento(d.getUrl());
        return anexo;
      }).collect(Collectors.toList()));
    }

    return dto;
  }

  @Transactional(readOnly = true)
  public DispensaReqDTO getDispensaByPedidoId(GetDispensaByPedidoIdQuery query) {
    if (query == null || !StringUtils.hasText(query.getPedidoId())) {
      return new DispensaReqDTO();
    }

    var e = dispensaRepository.findByPedidoId_Uuid(
        ValidationUtil.parseUuid(query.getPedidoId(), "Identificador do pedido"))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Dispensa nao encontrada",
            query.getPedidoId()));

    var dto = new DispensaReqDTO();
    dto.setColaborador(
        e.getPedidoId() != null && e.getPedidoId().getFunId() != null
            ? e.getPedidoId().getFunId().getUuid()
            : null);
    dto.setColaboradorNome(
        e.getPedidoId() != null && e.getPedidoId().getFunId() != null
            ? e.getPedidoId().getFunId().getNome()
            : null);
    dto.setDataInicio(e.getDataInicio());
    dto.setDataFim(e.getDataFim());
    dto.setHoraSaida(TimeUtils.intervalFormatToHHmm((e.getHoraInicio())));
    dto.setHoraEntrada(TimeUtils.intervalFormatToHHmm((e.getHoraFim())));
    var mins = TimeUtils.diffMinutes(e.getHoraInicio(), e.getHoraFim());
    dto.setTotalHoras(TimeUtils.formatMinutesToHHmm(mins));
    dto.setTipoMotivo(e.getTipoDispensa());
    dto.setMotivo(StringUtils.hasText(e.getDescricaoMotivo()) ? e.getDescricaoMotivo() : null);
    dto.setParecerResponsavel(e.getDecisaoResponsavel());
    dto.setObservacaoResponsavel(e.getObsResponsavel());
    dto.setObservacaoRh(e.getObsRh());

    if (e.getResponsavelId() != null) {
      responsavelEntityRepository.findById(e.getResponsavelId())
          .ifPresent(responsavel -> {
            dto.setResponsavel(responsavel.getFunId().getUuid());
            dto.setResponsavelNome(responsavel.getFunId().getNome());
          });
    }

    if (dto.getColaborador() != null && dto.getDataInicio() != null) {

      var inicioMes = dto.getDataInicio().withDayOfMonth(1);
      var fimMes = dto.getDataInicio().withDayOfMonth(dto.getDataInicio().lengthOfMonth());

      // Mesma regra do saldo (DispensaHorasService): só as aprovadas contam como usadas.
      var listaMes = dispensaRepository.findAllByPedidoId_FunId_UuidAndDataInicioBetweenAndEstado(
          dto.getColaborador(), inicioMes, fimMes, Estado.A);
      int totalMin = 0;
      for (var d : listaMes) {
        var minsItem = TimeUtils.diffMinutes(d.getHoraInicio(), d.getHoraFim());
        totalMin += minsItem;
      }
      dto.setHorasUsadasMes(TimeUtils.formatMinutesToHHmm(totalMin));
      // "Horas disponíveis" da spec = T_DISPENSA menos as horas usadas no mês, ou seja o
      // horasRestantes do GET dispensa/saldo, sem contar a própria dispensa (QA RG-008).
      dto.setHorasDisponiveis(dispensaHorasService
          .getHorasStatus(dto.getColaborador(), dto.getDataInicio(), e.getId()).getHorasRestantes());
    }

    var documentos = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DISPENSA.name(), e.getUuid());

    if (!CollectionUtils.isEmpty(documentos)) {
      dto.setDocumentos(documentos.stream().map(d -> {
        var anexo = new AnexoReqDTO();
        anexo.setId(d.getId() != null ? d.getId() : null);
        anexo.setTipoDocumentoId(d.getTpDocumentoId() != null ? d.getTpDocumentoId().getId() : null);
        anexo.setDocumento(d.getUrl());
        return anexo;
      }).collect(Collectors.toList()));
    }

    return dto;
  }


}
