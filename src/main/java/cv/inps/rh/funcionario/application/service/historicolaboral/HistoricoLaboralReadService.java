package cv.inps.rh.funcionario.application.service.historicolaboral;

import cv.inps.rh.funcionario.application.dto.*;
import cv.inps.rh.funcionario.application.queries.GetHistoricoLaboralQuery;
import cv.inps.rh.funcionario.application.queries.GetRelacaoLaboralByTiprelUuidQuery;
import cv.inps.rh.funcionario.application.queries.GetRelacaoLaboralByFunIdQuery;
import cv.inps.rh.funcionario.application.queries.GetRelacaoLaboralComboQuery;
import cv.inps.rh.funcionario.application.queries.GetRelacaoLaboralQuery;
import cv.inps.rh.shared.application.dto.ComboItemDTO;
import cv.inps.rh.shared.application.service.DominioService;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.FuncionarioEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.RhVHistLaboralEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TiposRelacionamentoEntityRepository;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.PageMapper;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static java.util.Optional.ofNullable;

@Service
@RequiredArgsConstructor
@Transactional
public class HistoricoLaboralReadService {

  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final RhVHistLaboralEntityRepository rhVHistLaboralEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final DominioService dominioService;

  public WrapperHistLaboralResponseDTO getHistoricoLaboral(GetHistoricoLaboralQuery query) {
    var pageRequest = PageRequest.of(
        Integer.parseInt(query.getPagina()),
        Integer.parseInt(query.getTamanho()));

    var di = StringUtils.isNotBlank(query.getDataInicio()) ? DateFormatter.stringToLocalDate(query.getDataInicio())
        : null;
    var df = StringUtils.isNotBlank(query.getDataFim()) ? DateFormatter.stringToLocalDate(query.getDataFim()) : null;

    // Mostra activos e pendentes; não mostra inactivos (I)
    var page = rhVHistLaboralEntityRepository.findByFunUuidWithFilters(
        query.getFuncionarioId(),
        java.util.List.of(Estado.A.name(), Estado.P.name(), Estado.I.name()),
        query.getReferencia(),
        query.getTipoSituacao(),
        query.getSituacaoLaboral(),
        di,
        df,
        pageRequest);

    var tipoMovLaboralDominio = dominioService.getDominioMap("TIPO_MOV_LABORAL");

    var data = page.getContent().stream().map(r -> {
      var dto = new HistoricoLaboralResponseDTO();
      dto.setUltimoMovimento(Objects.equals(r.getUltimoVinculo(), 1));
      dto.setTipoSituacao(r.getTipoSituacaoDesc());
      dto.setTipoSituacaoDesc(dominioService.traduzir(tipoMovLaboralDominio, r.getTipoSituacaoDesc()));
      dto.setTipoContrato(r.getTipoContratoDesc());
      dto.setVinculo(r.getVinculoDesc());
      dto.setDirecao(r.getDirecaoDesc());
      dto.setSeccao(r.getSeccaoDesc());
      dto.setCarreira(r.getCarreiraDesc());
      dto.setReferenciaEscalao(r.getReferenciaEscalaoDesc());
      dto.setCargo(r.getCargoDesc());
      dto.setSituacaoLaboral(r.getSituacaoLaboralDesc());
      dto.setId(r.getTiprelId());
      // uuid da LINHA = uuid do tipo de relacionamento (tiprel), nao do funcionario.
      dto.setUuid(r.getTiprelUuid() != null ? r.getTiprelUuid().toString() : null);
      dto.setUuidFuncionario(r.getFunUuid() != null ? r.getFunUuid().toString() : null);

      var dataInicio = r.getDataInicio() != null ? DateFormatter.localDateToString(r.getDataInicio())
          : StringUtils.EMPTY;
      var dataFim = r.getDataFim() != null ? DateFormatter.localDateToString(r.getDataFim()) : StringUtils.EMPTY;
      dto.setDataInicioFim(dataInicio.concat(" / ").concat(dataFim));

      return dto;
    }).toList();

    var wrapper = new WrapperHistLaboralResponseDTO();
    wrapper.setHistorico(data);
    PageMapper.fillPagination(page, wrapper);
    return wrapper;
  }

  public WrapperRelacaoLaboralSumaryDTO getRelacaoLaboral(GetRelacaoLaboralQuery query) {
    // A lista "Relação Laboral" mostra só o ATUAL (EST_ACT_ADM=1); o histórico tem ecrã próprio.
    // O filtro é opcional na query (passar null traria todos).
    var rows = tiposRelacionamentoEntityRepository.relacaoLaboralFromViewByFuncionario(query.getFuncionarioId(), 1);

    var tipoSalarioDominio = dominioService.getDominioMap("TIPO_SALARIO_VINCULO");

    var data = rows.stream().map(r -> {
      var dto = new RelacaoLaboralSumaryDTO();
      dto.setCarreiraId(r.getCarreiraId());
      dto.setCarreiraUuid(r.getCarreiraUuid());
      System.out.println("r.getSituacaoAtual():: " + r.getSituacaoAtual());
      dto.setSituacaoAtual(Objects.equals(r.getSituacaoAtual(), 1));
      dto.setVinculo(r.getVinculoDesc());
      dto.setDirecao(r.getDirecaoDesc());
      dto.setSeccao(r.getSeccaoDesc());
      dto.setCarreira(r.getCarreiraDesc());
      // Melhoria 2.2.1: a lista mostra o ESCALÃO (substitui a antiga "categoria"). Vem da vista
      // RH_V_RELACAO_LABORAL — que já resolve o escalão da carreira OU, quando o vínculo não tem
      // carreira, do próprio tiprel (RH_T_TIPOS_RELACIONAMENTO.ESCALAO_ID).
      dto.setEscalao(r.getEscalaoDesc());
      // flgSalario = TIPO_SALARIO_VINCULO do vínculo (SIM_PCCS/SIM_FORA_PCCS/NAO); vem da vista
      // RH_V_RELACAO_LABORAL (RH_T_PARAM_VINCULO.FLG_SALARIO). Desc traduzida pelo domínio.
      dto.setFlgSalario(r.getFlgSalario());
      dto.setFlgSalarioDesc(dominioService.traduzir(tipoSalarioDominio, r.getFlgSalario()));
      dto.setDataInicioFimCarreira(r.getDataCarreira());
      dto.setDataInicioFimContrato(r.getDataContrato());
      dto.setCargo(r.getCargoDesc());
      dto.setSituacaoLaboral(r.getSituacaoLaboralDesc());
      dto.setTiprelId(r.getTiprelId());
      dto.setTiprelUuid(r.getTiprelUuid());
      // PROCESSAMENTO da vista: >0 => já processado em folha (edição bloqueada no frontend)
      dto.setProcessamento(r.getProcessamento() != null && r.getProcessamento() > 0);
      dto.setEstado("A");
      return dto;
    }).collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));

    // Gestão Laboral pendente (P) ou em correção (C): ainda não é o atual, mas tem de aparecer para
    // se ver/corrigir. Vai no topo.
    UUID funUuid = null;
    try {
      funUuid = query.getFuncionarioId() != null ? UUID.fromString(query.getFuncionarioId()) : null;
    } catch (IllegalArgumentException ignored) {
      // identificador inválido: a vista já devolveu vazio
    }
    if (funUuid != null) {
      var pendentes = tiposRelacionamentoEntityRepository.findByFunId_UuidAndReferenteAndEstadoInOrderByIdDesc(
          funUuid, "GESTAO_LABORAL", List.of(Estado.P, Estado.C));
      for (int i = pendentes.size() - 1; i >= 0; i--)
        data.addFirst(resumoPendente(pendentes.get(i), tipoSalarioDominio));
    }

    var wrapper = new WrapperRelacaoLaboralSumaryDTO();
    wrapper.setContent(data);
    wrapper.setPageNumber(0);
    wrapper.setPageSize(data.size());
    wrapper.setTotalElements((long) data.size());
    wrapper.setTotalPages(1);
    wrapper.setFirst(true);
    wrapper.setLast(true);
    return wrapper;
  }

  public RelacaoLaboralDTO getRelacaoLaboralByTiprelUuid(GetRelacaoLaboralByTiprelUuidQuery query) {
    // Resolve o detalhe pelo UUID do tipo de relacionamento (tiprel), coerente com a lista e o
    // PUT. Assim clicar em qualquer linha (atual ou histórica) traz exatamente aquele tiprel.
    var entity = tiposRelacionamentoEntityRepository.findByUuid(UUID.fromString(query.getTiprelUuid()))
        .orElse(null);
    if (entity == null) {
      throw IgrpResponseStatusException.notFound("Histórico Laboral não encontrado");
    }
    return toDto(entity);
  }


  public RelacaoLaboralDTO getRelacaoLaboralByFunId(GetRelacaoLaboralByFunIdQuery query) {
    var idFunc = IdentificadorUnico.from(query.getIdFuncionario()).valor();
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(idFunc);
    return toDto(funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid()));
  }

  /**
   * Detalhe de um tiprel: ids do enquadramento (mobilidade, carreira/escalão/cargo, situação), as
   * flags do vínculo (o ecrã aplica as regras do contrato) e os dados próprios do registo
   * (tipo de relação laboral, datas, observação, moeda, estado).
   */
  private RelacaoLaboralDTO toDto(TiposRelacionamentoEntity entity) {
    var dto = new RelacaoLaboralDTO();
    dto.setTiprelUuid(entity.getUuid() != null ? entity.getUuid().toString() : null);
    dto.setEstado(entity.getEstado() != null ? entity.getEstado().name() : null);
    dto.setTipoRelacaoLaboral(entity.getTipoSituacao());
    dto.setDataInicio(entity.getDataInicio());
    dto.setDataFim(entity.getDataFim());
    dto.setObservacaoRelacao(entity.getObs());
    dto.setMoeda(entity.getMoeda());

    var contrato = entity.getContrVinculoId();
    if (contrato != null) {
      dto.setContrato(contrato.getTpContratoId() != null ? contrato.getTpContratoId().getNome()
          : null);
      var vinculo = contrato.getVinculoId();
      dto.setVinculo(vinculo != null ? vinculo.getNome() : null);
      // Flags do vínculo — o ecrã usa-as para bloquear carreira/escalão/cargo/salário (regras do
      // registo de contrato); o backend valida o mesmo.
      if (vinculo != null) {
        dto.setVinculoId(vinculo.getId());
        dto.setFlgCarreira(vinculo.getFlgCarreira());
        dto.setFlgSalario(vinculo.getFlgSalario());
        dto.setFlgCargo(vinculo.getFlgContrato());
      }
    }

    dto.setSalario(entity.getSalario() != null
        ? entity.getSalario()
        : (entity.getCarreiraId() != null ? entity.getCarreiraId().getSalario() : null));

    // Pendente/em correção ainda não é o atual: a "Situação Atual" pedida está no FLG_PROCESSA.
    var porValidar = entity.getEstado() == Estado.P || entity.getEstado() == Estado.C;
    dto.setSituacaoAtual((porValidar ? entity.getFlgProcessa() : entity.getEstActAdm()) + "");
    dto.setTemCarreira(entity.getCarreiraId() != null ? 1 : 0);

    var mob = entity.getMobId();
    if (mob != null) {
      dto.setTipoMobilidade(mob.getTipoSituacao());
      dto.setDirecao(mob.getInstidId() != null ? mob.getInstidId().getId() : null);
      dto.setSecao(mob.getSecaoId() != null ? mob.getSecaoId().getId() : null);
      dto.setDataInicioMobilidade(mob.getDataInicio());
      dto.setDataFimMobilidade(mob.getDataFim());
      dto.setLocalTrabalho(mob.getLocalTrabId() != null ? mob.getLocalTrabId().getId() : null);
      dto.setPais(mob.getLocalTrabId() != null && mob.getLocalTrabId().getPaisId() != null ? mob.getLocalTrabId().getPaisId().getNome() : null);
      dto.setIlha(mob.getLocalTrabId() != null && mob.getLocalTrabId().getIlhaId() != null ? mob.getLocalTrabId().getIlhaId().getNome() : null);
    }

    var car = entity.getCarreiraId();
    if (car != null) {
      dto.setTipoAlteracaoCarreira(car.getTipoSituacao());
      dto.setDataInicioCarreira(car.getDataInicio());
      dto.setDataFimCarreira(car.getDataFim());
      if (car.getCarrPccsId() != null) dto.setCarreira(car.getCarrPccsId().getId());
      if (car.getCategoriaId() != null) dto.setCategoria(car.getCategoriaId().getId());
    }
    // PCCS sem carreira: escalão está directamente no tiprel (ESCALAO_ID), não na carreira.
    var esc = car != null ? car.getEscalaoId() : entity.getEscalaoId();
    if (esc != null) {
      dto.setEscalao(esc.getId());
      // Sem carreira, a "Carreira" do ecrã é só o filtro dos escalões: a do próprio escalão.
      if (dto.getCarreira() == null && esc.getParamCarrId() != null) dto.setCarreira(esc.getParamCarrId().getId());
    }
    var cargo = entity.getCargoId();
    if (cargo != null)
      dto.setCargo(cargo.getId());

    var sit = entity.getSituacLaboralId();
    if (sit != null) {
      var paramSit = sit.getSituacaoLaboralId();
      dto.setSituacaoLaboral(paramSit != null ? paramSit.getId() : null);
      // TIPO_SITUACAO guardava o motivo em texto nos registos antigos; nos da Gestão Laboral é o tipo.
      dto.setMotivo(sit.getMotivoSitLabId() != null ? String.valueOf(sit.getMotivoSitLabId().getId())
          : ("SITUACAO_LABORAL".equals(sit.getTipoSituacao()) ? null : sit.getTipoSituacao()));
      dto.setDataInicioSituacao(sit.getDataInicio());
      dto.setDataFimSituacao(sit.getDataFim());
      dto.setObservacao(sit.getObs());
    }

    return dto;
  }

  /** Linha da lista para um movimento da Gestão Laboral ainda por validar/corrigir (não vem da vista). */
  private RelacaoLaboralSumaryDTO resumoPendente(TiposRelacionamentoEntity t, java.util.Map<String, String> tipoSalarioDominio) {
    var dto = new RelacaoLaboralSumaryDTO();
    dto.setEstado(t.getEstado() != null ? t.getEstado().name() : null);
    dto.setSituacaoAtual(false);
    dto.setTiprelId(t.getId());
    dto.setTiprelUuid(t.getUuid() != null ? t.getUuid().toString() : null);
    dto.setProcessamento(false);
    var contrato = t.getContrVinculoId();
    var vinculo = contrato != null ? contrato.getVinculoId() : null;
    if (vinculo != null) {
      dto.setVinculo(vinculo.getNome());
      dto.setFlgSalario(vinculo.getFlgSalario());
      dto.setFlgSalarioDesc(dominioService.traduzir(tipoSalarioDominio, vinculo.getFlgSalario()));
    }
    if (contrato != null) dto.setDataInicioFimContrato(periodo(contrato.getDataInicio(), contrato.getDataFim()));
    var mob = t.getMobId();
    if (mob != null) {
      dto.setDirecao(mob.getInstidId() != null ? mob.getInstidId().getNome() : null);
      dto.setSeccao(mob.getSecaoId() != null ? mob.getSecaoId().getNome() : null);
    }
    var car = t.getCarreiraId();
    if (car != null) {
      dto.setCarreiraId(car.getId());
      dto.setCarreiraUuid(car.getUuid() != null ? car.getUuid().toString() : null);
      dto.setCarreira(car.getCarrPccsId() != null ? car.getCarrPccsId().getNome() : null);
      dto.setDataInicioFimCarreira(periodo(car.getDataInicio(), car.getDataFim()));
    }
    var esc = car != null ? car.getEscalaoId() : t.getEscalaoId();
    // Como na vista RH_V_RELACAO_LABORAL: NIVEL_REFERENCIA || '/' || ESCALAO.
    if (esc != null)
      dto.setEscalao((esc.getNivelReferencia() != null ? esc.getNivelReferencia().toString() : "") + "/"
          + (esc.getEscalao() != null ? esc.getEscalao() : ""));
    // Cargo da carreira ou, sem carreira, do próprio tiprel (como na vista).
    var cargo = car != null && car.getCargoId() != null ? car.getCargoId() : t.getCargoId();
    if (cargo != null) dto.setCargo(cargo.getNome());
    var sit = t.getSituacLaboralId();
    if (sit != null && sit.getSituacaoLaboralId() != null) dto.setSituacaoLaboral(sit.getSituacaoLaboralId().getNome());
    return dto;
  }

  // Formato da vista (DATE || ' / ' || DATE com o NLS_DATE_FORMAT por omissão DD-MON-RR), ex. "03-MAY-26".
  private static final java.time.format.DateTimeFormatter DATA_VISTA =
      java.time.format.DateTimeFormatter.ofPattern("dd-MMM-yy", java.util.Locale.ENGLISH);

  private static String periodo(java.time.LocalDate inicio, java.time.LocalDate fim) {
    return dataVista(inicio) + " / " + dataVista(fim);
  }

  private static String dataVista(java.time.LocalDate data) {
    return data != null ? data.format(DATA_VISTA).toUpperCase(java.util.Locale.ENGLISH) : "";
  }

  private static String parteCombo(String valor) {
    return valor != null && !valor.isBlank() ? valor.trim() : "-";
  }

  // Escalão como no combo de escalões (ParamEscalaoMapper): "nível de referência/escalão", ex. "9/A"
  private static String escalaoLabel(
      cv.inps.rh.shared.infrastructure.persistence.entity.ParamEscalaoEntity escalao) {
    if (escalao == null) return null;
    return java.util.stream.Stream.of(
            escalao.getNivelReferencia() != null ? escalao.getNivelReferencia().toString().trim() : "",
            escalao.getEscalao() != null ? escalao.getEscalao().trim() : "")
        .filter(s -> !s.isEmpty())
        .collect(java.util.stream.Collectors.joining("/"));
  }

  public List<ComboItemDTO> getRelacaoLaboralCombo(GetRelacaoLaboralComboQuery query) {
    var uuid = UUID.fromString(query.getFuncionarioId());
    return tiposRelacionamentoEntityRepository
        .findAllComboByFuncionarioUuid(uuid)
        .stream()
        .map(t -> {
          var item = new ComboItemDTO();
          var contrato = t.getContrVinculoId();
          var sl = t.getSituacLaboralId();
          // Escalão: com carreira vem do escalão da carreira; PCCS sem carreira grava-o no tiprel
          // (mesma regra do DadosContratuaisMapper).
          var escalao = t.getCarreiraId() != null ? t.getCarreiraId().getEscalaoId() : t.getEscalaoId();
          // Formato: Contrato / Vínculo / Situação Laboral / Escalão ("-" quando não aplicável)
          var label = String.join(" / ",
              parteCombo(contrato != null && contrato.getTpContratoId() != null ? contrato.getTpContratoId().getNome() : null),
              parteCombo(contrato != null && contrato.getVinculoId() != null ? contrato.getVinculoId().getNome() : null),
              parteCombo(sl != null && sl.getSituacaoLaboralId() != null ? sl.getSituacaoLaboralId().getNome() : null),
              parteCombo(escalaoLabel(escalao)));
          item.setValue(t.getUuid().toString());
          item.setLabel(label);
          return item;
        })
        .toList();
  }

}
