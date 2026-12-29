package cv.inps.rh.configuracao.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.dto.ConfigurationResponseIdDTO;
import cv.inps.rh.configuracao.application.dto.VinculoLaboralRequestDTO;
import cv.inps.rh.configuracao.application.dto.VinculoLaboralResponseDTO;
import cv.inps.rh.configuracao.application.dto.VinculoSituacaoLaboralRequestDTO;
import cv.inps.rh.configuracao.application.dto.VinculoSituacaoLaboralResponseDTO;
import cv.inps.rh.configuracao.application.services.engine.ConfigurationProcess;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.configuracao.application.utils.ConfigurationUtils;
import cv.inps.rh.shared.application.constants.Domains;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamSitLaboralEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamVinculoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamVinculoEntity_;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamContratoEntity_;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.PageMapper;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Validator;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Transactional
@Service("param_vinculo_type")
public class ParamVinculoService extends ConfigurationProcess<VinculoLaboralRequestDTO> {

  private final ParamVinculoEntityRepository repository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final DomainEntityRepository domainEntityRepository;
  private final ParamSitLaboralEntityRepository situacaoLaboralEntityRepository;
  private final ParamSituacaoEntityRepository paramSituacaoEntityRepository;
  private final ParamContratoEntityRepository paramContratoEntityRepository;

  protected ParamVinculoService(ParamVinculoEntityRepository repository, TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository, DomainEntityRepository domainEntityRepository, Validator validator, ObjectMapper jsonMapper, ParamSitLaboralEntityRepository situacaoLaboralEntityRepository, ParamSituacaoEntityRepository paramSituacaoEntityRepository, ParamContratoEntityRepository paramContratoEntityRepository) {
    super(validator, jsonMapper, VinculoLaboralRequestDTO.class);
    this.repository = repository;
    this.tiposRelacionamentoEntityRepository = tiposRelacionamentoEntityRepository;
    this.domainEntityRepository = domainEntityRepository;
    this.situacaoLaboralEntityRepository = situacaoLaboralEntityRepository;
    this.paramSituacaoEntityRepository = paramSituacaoEntityRepository;
    this.paramContratoEntityRepository = paramContratoEntityRepository;
  }

  public List<VinculoSituacaoLaboralResponseDTO> listarSituacoesLaborais(String vinculoUuid) {
    var vinculo = repository.findByUuidOrThrow(UUID.fromString(vinculoUuid));
    return situacaoLaboralEntityRepository.findAllByVinculoIdAndEstadoNot(vinculo.getId(), Estado.E.name()).stream()
        .map(this::toSituacaoResponse)
        .toList();
  }

  public List<VinculoSituacaoLaboralResponseDTO> syncSituacoesLaborais(String vinculoUuid,
                                                                        List<VinculoSituacaoLaboralRequestDTO> items) {
    var vinculo = repository.findByUuidOrThrow(UUID.fromString(vinculoUuid));
    var existingList = situacaoLaboralEntityRepository.findAllByVinculoIdAndEstadoNot(vinculo.getId(), Estado.E.name());

    if (items == null) items = List.of();
    validarSituacoesRepetidas(items);

    for (var dto : items) {
      ParamSitLaboralEntity found = null;
      if (dto.getId() != null) {
        for (var e : existingList) {
          if (Objects.equals(e.getId(), dto.getId())) { found = e; break; }
        }
      }
      if (found != null) {
        var situacao = paramSituacaoEntityRepository.getReferenceById(dto.getSituacaoId());
        found.setParamSit(situacao);
      } else {
        var situacao = paramSituacaoEntityRepository.getReferenceById(dto.getSituacaoId());
        var obj = new ParamSitLaboralEntity();
        obj.setParamSit(situacao);
        obj.setVinculo(vinculo);
        obj.setEstado(Estado.A.name());
        existingList.add(obj);
      }
    }

    for (var existing : existingList) {
      boolean stillExists = items.stream()
          .anyMatch(dto -> Objects.equals(dto.getId(), existing.getId()));
      if (!stillExists && !"I".equals(existing.getEstado())) {
        existing.setEstado(Estado.E.name());
      }
    }

    situacaoLaboralEntityRepository.saveAll(existingList);

    return situacaoLaboralEntityRepository.findAllByVinculoIdAndEstadoNot(vinculo.getId(), Estado.E.name()).stream()
        .map(this::toSituacaoResponse)
        .toList();
  }

  /** A mesma situação laboral não pode ficar associada duas vezes ao vínculo. */
  private void validarSituacoesRepetidas(List<VinculoSituacaoLaboralRequestDTO> items) {
    var vistos = new java.util.HashSet<Long>();
    for (var dto : items) {
      if (dto.getSituacaoId() == null)
        throw IgrpResponseStatusException.badRequest("Indique a situação laboral em todas as linhas.");
      if (!vistos.add(dto.getSituacaoId())) {
        var nome = paramSituacaoEntityRepository.findById(dto.getSituacaoId()).map(x -> x.getNome()).orElse("indicada");
        throw IgrpResponseStatusException.conflict("A situação laboral «" + nome + "» está repetida. Cada situação só pode ser associada uma vez.");
      }
    }
  }

  private VinculoSituacaoLaboralResponseDTO toSituacaoResponse(ParamSitLaboralEntity entity) {
    var resp = new VinculoSituacaoLaboralResponseDTO();
    resp.setId(entity.getId());
    resp.setSituacaoId(entity.getParamSit() != null ? entity.getParamSit().getId() : null);
    resp.setSituacaoUuid(entity.getParamSit() != null && entity.getParamSit().getUuid() != null ? entity.getParamSit().getUuid().toString() : null);
    resp.setSituacaoDescricao(entity.getParamSit() != null ? entity.getParamSit().getNome() : null);
    resp.setEstado(entity.getEstado());
    return resp;
  }

  @Override
  public Object create(VinculoLaboralRequestDTO dto) {
    validarCodigoUnico(dto.getCodigo(), null);
    var e = new ParamVinculoEntity();
    e.setUuid(UuidCreator.getTimeOrderedEpoch());
    e.setCodigo(dto.getCodigo() != null ? dto.getCodigo().trim() : null);
    e.setNome(dto.getDescricao());
    e.setNomeNormalizado(ConfigurationUtils.normalizeAndSetToLowerCaseText(dto.getDescricao()));
    e.setFlgContrato(ConfigurationUtils.parseFlag(dto.getContrato()));
    e.setFlgCarreira(ConfigurationUtils.parseFlag(dto.getCarreira()));
    e.setFlgSalario(validarTipoSalario(dto.getRemuneracao()));
    e.setFlgTempoServico(ConfigurationUtils.parseFlag(dto.getTempoServico()));
    e.setParamContratoId(StringUtils.hasText(dto.getContratoId()) ? paramContratoEntityRepository.findByUuidOrThrow(UUID.fromString(dto.getContratoId())) : null);
    e.setEstado(Estado.A);
    repository.save(e);
    return new ConfigurationResponseIdDTO(e.getUuid().toString());
  }

  @Override
  public Object update(String uuid, VinculoLaboralRequestDTO dto) {
    var e = repository.findByUuidOrThrow(UUID.fromString(uuid));
    validarCodigoUnico(dto.getCodigo(), e.getId());
    e.setCodigo(dto.getCodigo() != null ? dto.getCodigo().trim() : null);
    e.setFlgContrato(ConfigurationUtils.parseFlag(dto.getContrato()));
    e.setNome(dto.getDescricao().trim());
    e.setNomeNormalizado(ConfigurationUtils.normalizeAndSetToLowerCaseText(dto.getDescricao()));
    e.setFlgCarreira(ConfigurationUtils.parseFlag(dto.getCarreira()));
    e.setFlgSalario(validarTipoSalario(dto.getRemuneracao()));
    e.setParamContratoId(StringUtils.hasText(dto.getContratoId()) ? paramContratoEntityRepository.findByUuidOrThrow(UUID.fromString(dto.getContratoId())) : null);
    e.setFlgTempoServico(ConfigurationUtils.parseFlag(dto.getTempoServico()));
    if (StringUtils.hasText(dto.getEstado()))
      e.setEstado(Estado.valueOf(dto.getEstado()));
    repository.save(e);
    return "";
  }

  /** O código identifica o vínculo: não pode repetir-se entre os registos não eliminados. */
  private void validarCodigoUnico(String codigo, Long idAtual) {
    if (!StringUtils.hasText(codigo)) return;
    if (repository.existsCodigoDuplicado(ConfigurationUtils.normalizarCodigo(codigo), idAtual, Estado.E))
      throw IgrpResponseStatusException.conflict("Já existe um tipo de vínculo com o código «" + codigo.trim() + "».");
  }

  /** Campos da lista que se podem ordenar (nome no DTO → atributo da entidade); o código tem ordem natural própria. */
  private static final Map<String, String> CAMPOS_ORDENAVEIS = Map.of(
      "descricao", ParamVinculoEntity_.NOME,
      "contratoDesc", ParamVinculoEntity_.FLG_CONTRATO,
      "carreiraDesc", ParamVinculoEntity_.FLG_CARREIRA,
      "remuneracaoDesc", ParamVinculoEntity_.FLG_SALARIO,
      "tempoServicoDesc", ParamVinculoEntity_.FLG_TEMPO_SERVICO,
      "paramContratoDesc", ParamVinculoEntity_.PARAM_CONTRATO_ID + "." + ParamContratoEntity_.NOME,
      "estado", ParamVinculoEntity_.ESTADO);

  @Override
  public Object read(String uuid) {

    var e = repository.findByUuidOrThrow(UUID.fromString(uuid));

    var domain = domainEntityRepository.getActiveDomainByCode(Domains.SIM_NAO_NUMBER.name());
    var salarioDomain = domainEntityRepository.getActiveDomainByCode(Domains.TIPO_SALARIO_VINCULO.name());

    return buildResponse(e, domain, salarioDomain);
  }

  /**
   * Valida o valor do campo "Tem Remuneração" contra o domínio TIPO_SALARIO_VINCULO
   * (SIM_PCCS/SIM_FORA_PCCS/NAO) e devolve-o normalizado (maiúsculas) para gravar. Modelo
   * "String crua + validação no service": a coluna é String; a garantia do domínio é aqui.
   */
  private String validarTipoSalario(String valor) {
    if (!StringUtils.hasText(valor)) return null;
    var v = valor.trim().toUpperCase();
    if (!cv.inps.rh.shared.application.constants.custom.TipoSalarioVinculo.isValido(v))
      throw IgrpResponseStatusException.badRequest(
          "Valor inválido para 'Tem Remuneração': " + valor + ". Esperado SIM_PCCS, SIM_FORA_PCCS ou NAO.");
    return v;
  }

  @NotNull
  private Object buildResponse(ParamVinculoEntity e, Map<String, String> domain, Map<String, String> salarioDomain) {
    var response = new VinculoLaboralResponseDTO();
    response.setId(e.getUuid().toString());
    response.setCodigo(e.getCodigo());
    response.setDescricao(e.getNome());
    response.setSalario(e.getFlgSalario());
    response.setContrato(e.getFlgContrato().toString());
    response.setContratoDesc(domain.get(e.getFlgContrato().toString()));
    response.setCarreira(e.getFlgCarreira().toString());
    response.setCarreiraDesc(domain.get(e.getFlgCarreira().toString()));
    response.setRemuneracao(e.getFlgSalario());
    response.setRemuneracaoDesc(e.getFlgSalario() != null ? salarioDomain.get(e.getFlgSalario()) : null);
    response.setTempoServico(e.getFlgTempoServico().toString());
    response.setTempoServicoDesc(domain.get(e.getFlgTempoServico().toString()));
    response.setEstado(e.getEstado().getCode());
    response.setEstadoDescricao(e.getEstado().getDescription());

    var paramContratoId = e.getParamContratoId();
    if (paramContratoId != null) {
      response.setContratoId(paramContratoId.getUuid().toString());
      response.setParamContratoDesc(paramContratoId.getNome());
    }

    return response;
  }

  @Override
  public Object list(Map<String, String> filters) {

    var pageable = ConfigurationUtils.buildDefaultPageRequest(filters, CAMPOS_ORDENAVEIS);
    var sortParam = filters.get("sort");
    var codigoDesc = sortParam != null && sortParam.trim().toLowerCase().startsWith("codigo,desc");

    var nome = filters.getOrDefault("descricao", null);
    var status = filters.containsKey(ParamVinculoEntity_.ESTADO)
        ? Estado.valueOf(filters.get(ParamVinculoEntity_.ESTADO))
        : Estado.A;

    Specification<ParamVinculoEntity> spec = (root, query, cb) -> {
      var predicates = new ArrayList<Predicate>();
      predicates.add(cb.equal(root.get(ParamVinculoEntity_.estado), status));
      if (StringUtils.hasText(nome)) {
        // Pesquisa no nome (sem maiúsculas) e no nome normalizado (sem acentos): o normalizado pode estar
        // desatualizado/nulo em registos antigos, e só por ele o "Contratado" não aparecia.
        var normalizedVal = "%" + ConfigurationUtils.normalizeAndSetToLowerCaseText(nome) + "%";
        var lowerVal = "%" + nome.trim().toLowerCase() + "%";
        predicates.add(cb.or(
            cb.like(cb.lower(root.get(ParamVinculoEntity_.nome)), lowerVal),
            cb.like(root.get(ParamVinculoEntity_.nomeNormalizado), normalizedVal)));
      }
      // Ordena pelo código em ordem natural (1.1, 2.1, 5.1, 6.1, 6.1.1, 6.1.2, 44.1, ...), por defeito
      // ou quando se ordena pela coluna Código; não se aplica à query de contagem da paginação.
      // Ordenação por outra coluna vem no pageable (o Spring substitui este orderBy).
      if (query != null && !Long.class.equals(query.getResultType())) {
        query.orderBy(ordemNaturalCodigo(root.get(ParamVinculoEntity_.codigo), cb, codigoDesc));
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };

    var data = repository.findAll(spec, pageable);
    var domain = domainEntityRepository.getActiveDomainByCode(Domains.SIM_NAO_NUMBER.name());
    var salarioDomain = domainEntityRepository.getActiveDomainByCode(Domains.TIPO_SALARIO_VINCULO.name());

    var response = new WrapperListDTO();
    PageMapper.fillPagination(data, response);
    response.setContent(data.getContent().stream()
        .map(e -> buildResponse(e, domain, salarioDomain))
            .toList());
    return response;
  }

  /**
   * Ordem natural de códigos do tipo "6.1.2": compara cada segmento numérico como número
   * (LPAD com zeros), para que 5.1 venha antes de 44.1 e 6.1 antes de 6.1.1.
   * Códigos sem parte numérica (ex.: "REQ") ficam no fim, ordenados alfabeticamente.
   */
  private static List<Order> ordemNaturalCodigo(Expression<String> codigo, CriteriaBuilder cb, boolean desc) {
    var orders = new ArrayList<Order>();
    for (int n = 1; n <= 3; n++) {
      var segmento = cb.function("REGEXP_SUBSTR", String.class, codigo,
          cb.literal("[0-9]+"), cb.literal(1), cb.literal(n));
      var segmentoPad = cb.function("LPAD", String.class, segmento, cb.literal(6), cb.literal("0"));
      // 1.º segmento em falta (código não numérico) -> fim; restantes em falta -> antes dos filhos
      var expr = cb.coalesce(segmentoPad, cb.literal(n == 1 ? "999999" : "000000"));
      orders.add(desc ? cb.desc(expr) : cb.asc(expr));
    }
    orders.add(desc ? cb.desc(codigo) : cb.asc(codigo));
    return orders;
  }

  @Override
  public void delete(String uuid) {

    var e = repository.findByUuidOrThrow(UUID.fromString(uuid));

    if (tiposRelacionamentoEntityRepository.existsByContrVinculoId_VinculoId(e))
      throw IgrpResponseStatusException.conflictByAnotherTableDependency(
          "Não é possível eliminar este tipo de vínculo porque já se encontra associado a uma ou mais relações laborais.");

    e.setEstado(Estado.E);
    repository.save(e);
  }
}
