package cv.inps.rh.configuracao.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.dto.ConfigurationResponseIdDTO;
import cv.inps.rh.configuracao.application.dto.PccsRequestDTO;
import cv.inps.rh.configuracao.application.dto.PccsResponseDTO;
import cv.inps.rh.configuracao.application.services.engine.ConfigurationProcess;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.configuracao.application.utils.ConfigurationUtils;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.PageMapper;
import cv.inps.rh.shared.util.PesquisaTexto;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Validator;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Transactional
@Service("pccs_type")
public class PccsService extends ConfigurationProcess<PccsRequestDTO> {

    private final ParamPccsEntityRepository pccsRepository;
    private final ParamCarreiraEntityRepository carreiraRepository;
    private final ParamCargoEntityRepository cargoRepository;
    private final ParamEscalaoEntityRepository escalaoRepository;
    private final ParamCategoriaEntityRepository categoriaRepository;

    public PccsService(
        Validator validator,
        ObjectMapper jsonMapper,
        ParamPccsEntityRepository pccsRepository,
        ParamCarreiraEntityRepository carreiraRepository,
        ParamCargoEntityRepository cargoRepository,
        ParamEscalaoEntityRepository escalaoRepository,
        ParamCategoriaEntityRepository categoriaRepository
    ) {
        super(validator, jsonMapper, PccsRequestDTO.class);
        this.pccsRepository = pccsRepository;
        this.carreiraRepository = carreiraRepository;
        this.cargoRepository = cargoRepository;
        this.escalaoRepository = escalaoRepository;
        this.categoriaRepository = categoriaRepository;
    }

    @Override
    public Object create(PccsRequestDTO dto) {
        validarDatas(dto);
        // Anterior = PCCS ativo mais recente que começa antes do novo (procurado antes de gravar o novo).
        // Antes era o ativo com a data de início mais recente, fosse ela qual fosse: um PCCS com início
        // anterior a outro fechava o PCCS errado, e a cópia vinha de um PCCS sem carreiras.
        var anteriorOpt = pccsRepository.findFirstByEstadoAndDataInicioBeforeOrderByDataInicioDesc(
            Estado.A, dto.getDataInicio());

        var pccs = new ParamPccsEntity();
        pccs.setUuid(UuidCreator.getTimeOrderedEpoch());
        pccs.setEstado(Estado.A);
        pccs.setDescricao(dto.getDescricao().trim());
        pccs.setDataInicio(dto.getDataInicio());
        pccs.setDataFim(dto.getDataFim());
        pccs.setFlgCopiaAnterior(dto.getFlgCopiaAnterior());
        pccs.setFlgFecharAnterior(dto.getFlgFecharAnterior());
        pccsRepository.save(pccs);

        if (anteriorOpt.isPresent()) {
            var anterior = anteriorOpt.get();

            if (Integer.valueOf(1).equals(dto.getFlgCopiaAnterior())) {
                copiarDadosDoPccsAnterior(anterior, pccs);
            }

            if (Integer.valueOf(1).equals(dto.getFlgFecharAnterior())) {
                fecharPccsAnterior(anterior, dto.getDataInicio());
            }
        }

        return new ConfigurationResponseIdDTO(pccs.getUuid().toString());
    }

    @Override
    public Object update(String uuid, PccsRequestDTO dto) {
        validarDatas(dto);
        var pccs = pccsRepository.findByUuidOrThrow(UUID.fromString(uuid));
        pccs.setDescricao(dto.getDescricao().trim());
        pccs.setDataInicio(dto.getDataInicio());
        pccs.setDataFim(dto.getDataFim());
        if (StringUtils.hasText(dto.getEstado())) {
            pccs.setEstado(Estado.valueOf(dto.getEstado()));
        }
        pccsRepository.save(pccs);
        return "";
    }

    @Override
    public Object read(String uuid) {
        var pccs = pccsRepository.findByUuidOrThrow(UUID.fromString(uuid));
        return buildResponse(pccs);
    }

    @Override
    public Object list(Map<String, String> filters) {
        var base = ConfigurationUtils.buildDefaultPageRequest(filters);
        var pageable = PageRequest.of(base.getPageNumber(), base.getPageSize(),
            Sort.by(Sort.Direction.DESC, ParamPccsEntity_.DATA_INICIO));

        var termos = PesquisaTexto.termos(filters.get("descricao"));
        var estado = filters.get(ParamPccsEntity_.ESTADO);
        // "data": PCCS em vigor nessa data (início <= data e sem fim ou fim >= data).
        var emVigor = StringUtils.hasText(filters.get("data")) ? LocalDate.parse(filters.get("data")) : null;

        Specification<ParamPccsEntity> spec = (root, _, cb) -> {
            var predicates = new ArrayList<Predicate>();
            if (StringUtils.hasText(estado))
                predicates.add(cb.equal(root.get(ParamPccsEntity_.estado), Estado.valueOf(estado)));
            if (!termos.isEmpty()) {
                var descricaoNorm = PesquisaTexto.normalizar(cb, root.get(ParamPccsEntity_.descricao));
                termos.forEach(t -> predicates.add(cb.like(descricaoNorm, PesquisaTexto.contem(t), PesquisaTexto.ESCAPE)));
            }
            if (emVigor != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get(ParamPccsEntity_.dataInicio), emVigor));
                predicates.add(cb.or(
                    cb.isNull(root.get(ParamPccsEntity_.dataFim)),
                    cb.greaterThanOrEqualTo(root.get(ParamPccsEntity_.dataFim), emVigor)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        var resultado = pccsRepository.findAll(spec, pageable);

        var response = new WrapperListDTO();
        PageMapper.fillPagination(resultado, response);
        response.setContent(resultado.getContent().stream()
            .map(this::buildResponse)
            .toList());
        return response;
    }

    @Override
    public void delete(String uuid) {
        var pccs = pccsRepository.findByUuidOrThrow(UUID.fromString(uuid));
        pccs.setEstado(Estado.I);
        pccsRepository.save(pccs);

        var carreiras = carreiraRepository.findAllByPccsId(pccs);
        for (var carreira : carreiras) {
            carreira.setEstado(Estado.I);
            carreiraRepository.save(carreira);

            cargoRepository.findAllByParamCarrId(carreira).forEach(cargo -> {
                cargo.setEstado(Estado.I);
                cargoRepository.save(cargo);
            });

            escalaoRepository.findAllByParamCarrId(carreira).forEach(escalao -> {
                escalao.setEstado(Estado.I);
                escalaoRepository.save(escalao);
            });
        }
    }

    private void fecharPccsAnterior(ParamPccsEntity anterior, LocalDate inicioNovo) {
        anterior.setEstado(Estado.I);
        // Fica em vigor até à véspera do novo (se ainda não tinha fim ou o fim ia além disso).
        var fim = inicioNovo.minusDays(1);
        if (anterior.getDataFim() == null || anterior.getDataFim().isAfter(fim))
            anterior.setDataFim(fim);
        pccsRepository.save(anterior);

        var carreiras = carreiraRepository.findAllByPccsId(anterior);
        for (var carreira : carreiras) {
            carreira.setEstado(Estado.I);
            carreiraRepository.save(carreira);

            cargoRepository.findAllByParamCarrId(carreira).forEach(cargo -> {
                cargo.setEstado(Estado.I);
                cargoRepository.save(cargo);
            });

            escalaoRepository.findAllByParamCarrId(carreira).forEach(escalao -> {
                escalao.setEstado(Estado.I);
                escalaoRepository.save(escalao);
            });
        }
    }

    private void copiarDadosDoPccsAnterior(ParamPccsEntity anterior, ParamPccsEntity novopccs) {
        var carreiras = carreiraRepository.findAllByPccsId(anterior);
        for (var carreiraOrigem : carreiras) {
            var novaCarreira = new ParamCarreiraEntity();
            novaCarreira.setUuid(UuidCreator.getTimeOrderedEpoch());
            novaCarreira.setEstado(Estado.A);
            novaCarreira.setNome(carreiraOrigem.getNome());
            novaCarreira.setCodigo(carreiraOrigem.getCodigo());
            novaCarreira.setPccsId(novopccs);
            carreiraRepository.save(novaCarreira);

            var categoriasNovas = copiarCategorias(carreiraOrigem, novaCarreira);
            copiarCargos(carreiraOrigem, novaCarreira);
            copiarEscaloes(carreiraOrigem, novaCarreira, categoriasNovas);
        }
    }

    /** Copia as categorias ativas e devolve o mapa id da categoria de origem → categoria copiada. */
    private Map<Long, ParamCategoriaEntity> copiarCategorias(ParamCarreiraEntity origem, ParamCarreiraEntity destino) {
        var copiadas = new HashMap<Long, ParamCategoriaEntity>();
        var categorias = categoriaRepository.findAllByEstadoAndParamCarrId(Estado.A, origem);
        for (var cat : categorias) {
            var novaCategoria = new ParamCategoriaEntity();
            novaCategoria.setUuid(UuidCreator.getTimeOrderedEpoch());
            novaCategoria.setEstado(Estado.A);
            novaCategoria.setParamCarrId(destino);
            novaCategoria.setNome(cat.getNome());
            novaCategoria.setCodigo(cat.getCodigo());
            categoriaRepository.save(novaCategoria);
            copiadas.put(cat.getId(), novaCategoria);
        }
        return copiadas;
    }

    private void copiarCargos(ParamCarreiraEntity origem, ParamCarreiraEntity destino) {
        var cargos = cargoRepository.findAllByEstadoAndParamCarrId_Id(Estado.A, origem.getId());
        for (var cargo : cargos) {
            var novoCargo = new ParamCargoEntity();
            novoCargo.setUuid(UuidCreator.getTimeOrderedEpoch());
            novoCargo.setEstado(Estado.A);
            novoCargo.setNome(cargo.getNome());
            novoCargo.setNomeNormalizado(cargo.getNomeNormalizado());
            novoCargo.setDirigente(cargo.getDirigente());
            novoCargo.setParamCarrId(destino);
            cargoRepository.save(novoCargo);
        }
    }

    private void copiarEscaloes(ParamCarreiraEntity origem, ParamCarreiraEntity destino,
        Map<Long, ParamCategoriaEntity> categoriasNovas) {
        var escaloes = escalaoRepository.findAllByEstadoAndParamCarrId_Id(Estado.A, origem.getId());
        for (var escalao : escaloes) {
            var novoEscalao = new ParamEscalaoEntity();
            novoEscalao.setUuid(UuidCreator.getTimeOrderedEpoch());
            novoEscalao.setEstado(Estado.A);
            novoEscalao.setCodigo(escalao.getCodigo());
            novoEscalao.setParamCarrId(destino);
            // Liga à categoria copiada para o novo PCCS (antes ficava na categoria do PCCS anterior).
            var categoriaOrigem = escalao.getParamCategoriaId();
            novoEscalao.setParamCategoriaId(categoriaOrigem == null ? null
                : categoriasNovas.getOrDefault(categoriaOrigem.getId(), categoriaOrigem));
            novoEscalao.setNivelReferencia(escalao.getNivelReferencia());
            novoEscalao.setEscalao(escalao.getEscalao());
            novoEscalao.setValor(escalao.getValor());
            novoEscalao.setDataInicio(escalao.getDataInicio());
            escalaoRepository.save(novoEscalao);
        }
    }

    private void validarDatas(PccsRequestDTO dto) {
        if (dto.getDataInicio() != null && dto.getDataFim() != null && dto.getDataFim().isBefore(dto.getDataInicio()))
            throw IgrpResponseStatusException.badRequest("A data fim não pode ser anterior à data início.");
    }

    private Object buildResponse(ParamPccsEntity pccs) {
        var dto = new PccsResponseDTO();
        dto.setId(pccs.getUuid() != null ? pccs.getUuid().toString() : String.valueOf(pccs.getId()));
        dto.setDescricao(pccs.getDescricao());
        dto.setDataInicio(pccs.getDataInicio());
        dto.setDataFim(pccs.getDataFim());
        dto.setFlgCopiaAnterior(pccs.getFlgCopiaAnterior());
        dto.setFlgFecharAnterior(pccs.getFlgFecharAnterior());
        dto.setEstado(pccs.getEstado().getCode());
        dto.setEstadoDescricao(pccs.getEstado().getDescription());
        return dto;
    }
}
