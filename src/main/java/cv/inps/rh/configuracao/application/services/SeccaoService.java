package cv.inps.rh.configuracao.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.dto.*;
import cv.inps.rh.configuracao.application.services.engine.ConfigurationProcess;
import cv.inps.rh.configuracao.application.services.model.SectionData;
import cv.inps.rh.configuracao.application.utils.ConfigurationUtils;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.SecaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.DirecaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.SecaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TiposRelacionamentoEntityRepository;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Transactional
@Service("seccao_type")
public class SeccaoService extends ConfigurationProcess<SeccaoRequestDTO> {

  private final SecaoEntityRepository secaoRepository;
  private final DirecaoEntityRepository instituicaoRepository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;

  protected SeccaoService(
      Validator validator, ObjectMapper jsonMapper,
      SecaoEntityRepository secaoRepository,
      DirecaoEntityRepository instituicaoRepository, TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository
  ) {
    super(validator, jsonMapper, SeccaoRequestDTO.class);
    this.secaoRepository = secaoRepository;
    this.instituicaoRepository = instituicaoRepository;
    this.tiposRelacionamentoEntityRepository = tiposRelacionamentoEntityRepository;
  }

  @Override
  public Object create(SeccaoRequestDTO dto) {

    var section = new SecaoEntity();
    section.setUuid(UuidCreator.getTimeOrderedEpoch());
    section.setEstado(Estado.A);
    section.setNome(dto.getDescricao());
    section.setNomeNormalizado(ConfigurationUtils.normalizeAndSetToLowerCaseText(dto.getDescricao()));
    section.setInstId(instituicaoRepository.findByIdOrThrow(Long.valueOf(dto.getDirecaoId())));
    secaoRepository.save(section);

    return new ConfigurationResponseIdDTO(section.getUuid().toString());
  }

  @Override
  public Object update(String uuid, SeccaoRequestDTO dto) {

    var section = secaoRepository.findByUuidOrThrow(UUID.fromString(uuid));
    section.setNome(dto.getDescricao());
    section.setNomeNormalizado(ConfigurationUtils.normalizeAndSetToLowerCaseText(dto.getDescricao()));
    section.setInstId(instituicaoRepository.findByIdOrThrow(Long.valueOf(dto.getDirecaoId())));
    if (StringUtils.hasText(dto.getEstado()))
      section.setEstado(Estado.valueOf(dto.getEstado()));
    secaoRepository.save(section);

    return "";
  }

  @Override
  public Object read(String uuid) {
    var entity = secaoRepository.findByUuidOrThrow(UUID.fromString(uuid));
    return buildResponse(entity);
  }

  @Override
  public Object list(Map<String, String> filters) {

    Long direcaoId = StringUtils.hasText(filters.get("direcaoId")) ? Long.valueOf(filters.get("direcaoId")) : null;
    // Pesquisa pelo nome da unidade (sem maiúsculas nem acentos); as direções sem unidades encontradas saem da árvore.
    var search = ConfigurationUtils.normalizeAndSetToLowerCaseText(filters.get("search"));

    var rows = secaoRepository.getAllData(direcaoId)
        .stream()
        .filter(sd -> !StringUtils.hasText(search) || (sd.seccaoNome() != null
            && ConfigurationUtils.normalizeAndSetToLowerCaseText(sd.seccaoNome()).contains(search)))
        .collect(Collectors.groupingBy(
            SectionData::direcaoId,
            LinkedHashMap::new,
            Collectors.toList()
        ))
        .values()
        .stream()
        .map(sdList -> {

          var first = sdList.getFirst();

          var dir = new DirecaoRowDTO();
          dir.setDirecaoId(first.direcaoId());
          dir.setNome(first.direcaoNome());
          dir.setEstadoDirecao(first.estadoDirecao());

          dir.setSeccao(
              sdList.stream()
                  .map(sd -> {
                    var sec = new SeccaoRowDTO();
                    sec.setSeccaoId(sd.seccaoId().toString());
                    sec.setNome(sd.seccaoNome());
                    sec.setEstadoSeccao(sd.estadoSeccao().toString());
                    return sec;
                  })
                  .toList()
          );

          return dir;
        })
        .toList();

    var response = new EstruturaOrganizacionalDTO();
    response.setDirecao(rows);

    return response;
  }

  @Override
  public void delete(String uuid) {

    var section = secaoRepository.findByUuidOrThrow(UUID.fromString(uuid));

    if (tiposRelacionamentoEntityRepository.existsByMobId_SecaoId(section))
      throw IgrpResponseStatusException.conflictByAnotherTableDependency(
          "Não é possível eliminar esta unidade orgânica porque já se encontra associada a um ou mais colaboradores.");

    section.setEstado(Estado.E);
    secaoRepository.save(section);
  }

  private SeccaoResponseDTO buildResponse(SecaoEntity s) {
    var dto = new SeccaoResponseDTO();
    if (Objects.nonNull(s.getInstId())) {
      dto.setDirecaoId(s.getInstId().getId().toString());
      dto.setDireccao(s.getInstId().getNome());
    }
    dto.setDescricao(s.getNome());
    dto.setId(s.getUuid().toString());
    dto.setEstadoDescricao(s.getEstado().getDescription());
    dto.setEstado(s.getEstado().getCode());
    return dto;
  }
}
