package cv.inps.rh.configuracao.application.services;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.commands.CreateManualFuncaoCommand;
import cv.inps.rh.configuracao.application.commands.UpdateManualFuncaoCommand;
import cv.inps.rh.configuracao.application.dto.ManualFuncaoResponseDTO;
import cv.inps.rh.configuracao.application.dto.WrapperListaManualFuncaoDTO;
import cv.inps.rh.configuracao.application.queries.GetListaManualFuncaoQuery;
import cv.inps.rh.configuracao.application.queries.GetManualFuncaoQuery;
import cv.inps.rh.configuracao.infrastructure.mappers.ManualFuncaoMapper;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.ParamManualFuncaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.DirecaoEntityRepository;
import cv.inps.rh.shared.util.PageMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

@Service
public class ManualFuncaoService {

  private static final String ESTADO_ATIVO = "A";
  private static final String ESTADO_ELIMINADO = "E";

  private final ParamManualFuncaoEntityRepository manualRepository;
  private final DirecaoEntityRepository instituicaoRepository;
  private final SecaoEntityRepository secaoRepository;
  private final ParamCargoEntityRepository cargoRepository;
  private final ParamCarreiraEntityRepository carreiraRepository;
  private final ManualFuncaoMapper mapper;

  public ManualFuncaoService(
      ParamManualFuncaoEntityRepository manualRepository,
      DirecaoEntityRepository instituicaoRepository,
      SecaoEntityRepository secaoRepository,
      ParamCargoEntityRepository cargoRepository,
      ParamCarreiraEntityRepository carreiraRepository,
      ManualFuncaoMapper mapper) {
    this.manualRepository = manualRepository;
    this.instituicaoRepository = instituicaoRepository;
    this.secaoRepository = secaoRepository;
    this.cargoRepository = cargoRepository;
    this.carreiraRepository = carreiraRepository;
    this.mapper = mapper;
  }

  @Transactional
  public ResponseEntity<Map<String, ?>> registar(CreateManualFuncaoCommand command) {

    var dto = command.getManualfuncaorequest();

    var entity = new ParamManualFuncaoEntity();
    entity.setUuid(UuidCreator.getTimeOrderedEpoch());
    entity.setEstado(ESTADO_ATIVO);
    entity.setDescricao(dto.getDescricao());

    entity.setInstitId(instituicaoRepository.findByIdOrThrow(dto.getInstitId()));

    if (dto.getSeccaoId() != null) {
      entity.setSeccaoId(secaoRepository.findByIdOrThrow(dto.getSeccaoId()));
    }

    if (dto.getCargoId() != null) {
      var cargo = cargoRepository.findById(dto.getCargoId())
          .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND,
              "ParamCargoEntity not found for id: " + dto.getCargoId()));
      entity.setCargo(cargo);
    }

    if (dto.getCarrPccsId() != null) {
      entity.setCarreira(carreiraRepository.findByIdOrThrow(dto.getCarrPccsId()));
    }

    manualRepository.save(entity);

    return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", entity.getUuid()));
  }

  @Transactional(readOnly = true)
  public WrapperListaManualFuncaoDTO listar(GetListaManualFuncaoQuery query) {

    var page = Integer.parseInt(query.getPageNumber());
    var size = Integer.parseInt(query.getPageSize());
    var pageable = PageRequest.of(page, size);

    Specification<ParamManualFuncaoEntity> spec = (root, _, cb) -> {
      var predicates = new ArrayList<Predicate>();

      predicates.add(cb.equal(root.get("estado"), ESTADO_ATIVO));

      if (query.getCargoId() != null) {
        predicates.add(cb.equal(root.get("cargo").get("id"), query.getCargoId()));
      }

      if (query.getCarrPccsId() != null) {
        predicates.add(cb.equal(root.get("carreira").get("id"), query.getCarrPccsId()));
      }

      if (query.getInstitId() != null) {
        predicates.add(cb.equal(root.get("institId").get("id"), query.getInstitId()));
      }

      if (query.getSeccaoId() != null) {
        predicates.add(cb.equal(root.get("seccaoId").get("id"), query.getSeccaoId()));
      }

      if (query.getConteudo() != null) {
        predicates.add(cb.like(cb.lower(root.get("descricao")), "%"+query.getConteudo().toLowerCase()+ "%"));
      }

      return cb.and(predicates.toArray(new Predicate[0]));
    };

    var resultPage = manualRepository.findAll(spec, pageable);

    var response = new WrapperListaManualFuncaoDTO();
    PageMapper.fillPagination(resultPage, response);
    response.setContent(resultPage.getContent().stream().map(mapper::toResponse).toList());
    return response;
  }

  @Transactional(readOnly = true)
  public ManualFuncaoResponseDTO obter(GetManualFuncaoQuery query) {
    return obter(query.getId());
  }

  @Transactional(readOnly = true)
  public ManualFuncaoResponseDTO obter(String id) {
    var uuid = parseUuid(id);
    var entity = manualAtivo(uuid);
    return mapper.toResponse(entity);
  }

  @Transactional
  public ResponseEntity<Map<String, ?>> atualizar(UpdateManualFuncaoCommand command) {
    var uuid = parseUuid(command.getId());
    var dto = command.getManualfuncaorequest();

    // Um manual eliminado não volta pela edição (antes o estado era reposto a A aqui).
    var entity = manualAtivo(uuid);

    entity.setDescricao(dto.getDescricao());
    entity.setInstitId(instituicaoRepository.findByIdOrThrow(dto.getInstitId()));

    if (dto.getSeccaoId() != null) {
      entity.setSeccaoId(secaoRepository.findByIdOrThrow(dto.getSeccaoId()));
    } else {
      entity.setSeccaoId(null);
    }

    // Cargo é opcional (o ecrã passou a ter só "Carreira / Cargo"): como no registo, só se procura quando vem.
    // Antes fazia findById(null) e qualquer edição sem cargo dava 400 "The given id must not be null" (QA AV-20).
    if (dto.getCargoId() != null) {
      entity.setCargo(cargoRepository.findById(dto.getCargoId())
          .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND, "ParamCargoEntity not found for id: " + dto.getCargoId())));
    } else {
      entity.setCargo(null);
    }

    if (dto.getCarrPccsId() != null) {
      entity.setCarreira(carreiraRepository.findByIdOrThrow(dto.getCarrPccsId()));
    } else {
      entity.setCarreira(null);
    }

    if (!ESTADO_ATIVO.equals(entity.getEstado())) {
      entity.setEstado(ESTADO_ATIVO);
    }

    manualRepository.save(entity);

    return ResponseEntity.ok(Map.of("id", entity.getUuid()));
  }

  /**
   * Eliminar (folha de transações, Parametrização / Manual de Funções). Nenhuma tabela aponta para o
   * manual: a avaliação procura-o pela direção e carreira/cargo e só considera os ativos. Por isso a
   * eliminação é lógica (estado E), como nas outras listas com estado, e o manual sai logo das
   * pesquisas e da ficha de avaliação.
   */
  @Transactional
  public ResponseEntity<Map<String, ?>> eliminar(String id) {
    var entity = manualAtivo(parseUuid(id));
    entity.setEstado(ESTADO_ELIMINADO);
    manualRepository.save(entity);
    return ResponseEntity.ok(Map.of("id", entity.getUuid(), "mensagem", "Manual de funções eliminado."));
  }

  private ParamManualFuncaoEntity manualAtivo(UUID uuid) {
    return manualRepository.findByUuid(uuid)
        .filter(m -> !ESTADO_ELIMINADO.equals(m.getEstado()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Manual de funções não encontrado."));
  }

  private UUID parseUuid(String raw) {
    try {
      return UUID.fromString(raw);
    } catch (Exception e) {
      throw IgrpResponseStatusException.badRequest("UUID inválido: " + raw);
    }
  }
}
