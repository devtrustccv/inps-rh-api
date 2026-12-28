package cv.inps.rh.processamento.domain.service;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.processamento.application.constants.SoatStatus;
import cv.inps.rh.processamento.application.dto.*;
import cv.inps.rh.processamento.domain.service.model.SoatAggregateDTO;
import cv.inps.rh.processamento.domain.service.model.SoatPdfResult;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.detalhe.DetalheAlteracoes;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.config.ApplicationAuditorAware;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.DadosApoliceEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.DadosInstituicaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatDetalheEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatViewEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.PageMapper;
import cv.inps.rh.shared.util.PdfGenerator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.ParameterMode;
import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import static java.util.Optional.ofNullable;

@Service
@RequiredArgsConstructor
public class SoatService {

  private static final Logger LOGGER = LoggerFactory.getLogger(SoatService.class);

  private static final String YEAR_MONTH_PATTERN_FORMATTER = "%d%02d";
  private static final String PACKAGE_SOAT = "RH_PK_GERA_SOAT_DB";
  private static final DateTimeFormatter DATA_FICHEIRO = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  private static final long DIAS_MES = 30;
  private static final BigDecimal HORAS_SEMANA = BigDecimal.valueOf(44);
  private static final BigDecimal MESES_ANO = BigDecimal.valueOf(12);
  private static final Long ILHA_SANTIAGO = 12387L;

  private final SoatEntityRepository soatRepository;
  private final DadosInstituicaoEntityRepository dadosInstituicaoRepository;
  private final DadosApoliceEntityRepository dadosApoliceRepository;
  private final SoatDetalheEntityRepository soatDetalheRepository;
  private final GeografiaEntityRepository geografiaEntityRepository;
  private final SoatViewEntityRepository soatViewEntityRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final ValidacaoDetalheEntityRepository validacaoDetalheRepository;
  private final DetalheAlteracoes detalheAlteracoes;
  private final SoatDetalheCampos soatDetalheCampos;
  private final ApplicationAuditorAware auditorAware;
  private final PdfGenerator pdfGenerator;
  private final EntityManager entityManager;

  @Transactional
  public SuccessResponseDTO criarSoat(Integer ano, Integer mes) {

    if (mes < 1 || mes > 12)
      throw IgrpResponseStatusException.badRequest("Mês de referência inválido: " + mes);

    if (soatRepository.findFirstByAnoReferenteAndMesReferenteOrderByIdDesc(ano, mes).isPresent())
      throw IgrpResponseStatusException.badRequest(
          "Já existe um SOAT para %d/%02d. Use Ver Detalhes ou Restaurar.".formatted(ano, mes));

    executarProcedimento("REGISTAR_LISTA_SOAT", ano, mes);

    return soatGerado(ano, mes, "SOAT criado com sucesso.");
  }

  /** Volta a gerar o SOAT do mês a partir do processamento; perde as alterações manuais. */
  @Transactional
  public SuccessResponseDTO restaurarSoat(String uuid) {

    var soat = soatRepository.findByUuidOrThrow(uuid);
    validarAberto(soat);

    validacaoEntityRepository.anularPendentesDeSoat(soat.getId());
    executarProcedimento("RESTAURAR", soat.getAnoReferente(), soat.getMesReferente());

    return soatGerado(soat.getAnoReferente(), soat.getMesReferente(), "SOAT restaurado com sucesso.");
  }

  /** As duas procedures têm a mesma assinatura e devolvem o motivo em P_MSG quando não geram nada. */
  private void executarProcedimento(String nome, Integer ano, Integer mes) {
    String mensagem;
    try {
      var chamada = entityManager.createStoredProcedureQuery(PACKAGE_SOAT + "." + nome)
          .registerStoredProcedureParameter("P_ANO", Integer.class, ParameterMode.IN)
          .registerStoredProcedureParameter("P_MES", Integer.class, ParameterMode.IN)
          .registerStoredProcedureParameter("P_USER_REGISTO_NAME", String.class, ParameterMode.IN)
          .registerStoredProcedureParameter("P_MSG", String.class, ParameterMode.OUT)
          .setParameter("P_ANO", ano)
          .setParameter("P_MES", mes)
          .setParameter("P_USER_REGISTO_NAME", auditorAware.getCurrentAuditor().orElse("system"));
      chamada.execute();
      mensagem = (String) chamada.getOutputParameterValue("P_MSG");
    } catch (PersistenceException | DataAccessException e) {
      LOGGER.error("Erro no procedimento {}.{} ({}/{})", PACKAGE_SOAT, nome, ano, mes, e);
      throw IgrpResponseStatusException.badRequest(
          "Não foi possível gerar o SOAT: erro no procedimento " + PACKAGE_SOAT + "." + nome + ".");
    }
    if (StringUtils.hasText(mensagem))
      throw IgrpResponseStatusException.badRequest(mensagem);
  }

  private SuccessResponseDTO soatGerado(Integer ano, Integer mes, String mensagem) {
    var soat = soatRepository.findFirstByAnoReferenteAndMesReferenteOrderByIdDesc(ano, mes)
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("O procedimento não gerou o SOAT do mês."));
    return new SuccessResponseDTO(true, soat.getUuid(), mensagem, List.of());
  }

  private static void validarAberto(SoatEntity soat) {
    if (SoatStatus.F.getCode().equals(soat.getEstado()))
      throw IgrpResponseStatusException.badRequest("O SOAT está finalizado e não pode ser alterado.");
  }

  @Transactional(readOnly = true)
  public WrapperListDTO listSoat(Integer anoReferente, Integer mesReferente, Integer page, Integer size) {

    var data = soatRepository.findSoatPage(anoReferente, mesReferente, PageRequest.of(page, size));

    var ids = data.getContent().stream().map(SoatEntity::getId).toList();

    Map<Long, SoatAggregateDTO> agregadosPorId = ids.isEmpty()
        ? Map.of()
        : soatRepository.findAgregadosByIds(ids).stream()
        .collect(Collectors.toMap(SoatAggregateDTO::soatId, a -> a));
    var porValidar = totalPorValidar(ids);

    var soatStatus = SoatStatus.codeDescriptionMap();

    var resultPage = data.map(s -> {

          var aggregate = agregadosPorId.getOrDefault(
              s.getId(), new SoatAggregateDTO(s.getId(), BigDecimal.ZERO, 0L)
          );

          return new SoapRowResponseDTO(
              s.getUuid(),
              YEAR_MONTH_PATTERN_FORMATTER.formatted(s.getAnoReferente(), s.getMesReferente()),
              s.getCreatedDate(),
              aggregate.totalRemuneracao().add(porValidar.getOrDefault(s.getId(), BigDecimal.ZERO)),
              aggregate.totalColaboradores(),
              soatStatus.getOrDefault(s.getEstado(), s.getEstado()),
              s.getEstado()
          );
        })
        .stream()
        .toList();

    var response = new WrapperListDTO();
    PageMapper.fillPagination(data, response);
    response.setContent(resultPage);

    return response;
  }

  @Transactional
  public void finalizarSoat(String uuid) {
    var soat = soatRepository.findByUuidOrThrow(uuid);
    validarAberto(soat);
    if (soatDetalheRepository.existsBySoat_IdAndEstado(soat.getId(), Estado.P.name()))
      throw IgrpResponseStatusException.badRequest(
          "Há alterações por validar. Valide-as ou rejeite-as antes de finalizar o SOAT.");
    soat.setEstado(SoatStatus.F.getCode());
    soatRepository.save(soat);
  }

  @Transactional
  public synchronized DadosInstituicaoResponseDTO salvarDadosInstituicao(DadosInstituicaoRequestDTO request) {

    validarApolices(request.getApolices());

    dadosInstituicaoRepository.findFirstByEstadoOrderByIdDesc(Estado.A.getCode())
        .ifPresent(atual -> {
          atual.setEstado(Estado.I.getCode());
          dadosInstituicaoRepository.saveAndFlush(atual);
        });

    var novo = new DadosInstituicaoEntity();
    novo.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
    novo.setEstado(Estado.A.getCode());
    novo.setNome(request.getNome());
    novo.setNif(request.getNif());
    novo.setCodCae(request.getCodCae());
    novo.setAtividadeEconomica(request.getAtividadeEconomica());
    novo.setNumCertidaoComercial(request.getNumCertidaoComercial());
    novo.setDataValidade(request.getDataValidade());
    novo.setTelefone(request.getTelefone());
    novo.setLocalidade(request.getLocalidade());
    novo.setEmail(request.getEmail());
    novo.setMorada(request.getMorada());
    novo.setConcelhoId(request.getConcelhoId());

    var gravado = dadosInstituicaoRepository.save(novo);
    gravarApolices(gravado, request.getApolices());

    return toResponse(gravado);
  }

  /** O ficheiro é por apólice e cada colaborador pertence a uma só: a ilha não se pode repetir. */
  private static void validarApolices(List<ApoliceDTO> apolices) {
    if (apolices == null)
      return;
    var numeros = new HashSet<String>();
    var ilhas = new HashSet<Long>();
    for (var apolice : apolices) {
      if (!numeros.add(apolice.getNumApolice().trim()))
        throw IgrpResponseStatusException.badRequest("Apólice repetida: " + apolice.getNumApolice());
      for (var ilha : apolice.getIlhaIds())
        if (!ilhas.add(ilha))
          throw IgrpResponseStatusException.badRequest("Cada ilha só pode estar numa apólice.");
    }
  }

  /** Cada gravação cria uma nova versão da instituição; as apólices ativas passam para essa versão. */
  private void gravarApolices(DadosInstituicaoEntity instituicao, List<ApoliceDTO> apolices) {

    var atuais = dadosApoliceRepository.findByEstadoOrderByNumApoliceAscIlhaIdAsc(Estado.A.getCode());

    if (apolices == null) {
      atuais.forEach(a -> a.setDadosInstituicao(instituicao));
      dadosApoliceRepository.saveAll(atuais);
      return;
    }

    atuais.forEach(a -> a.setEstado(Estado.I.getCode()));
    dadosApoliceRepository.saveAll(atuais);

    var novas = new ArrayList<DadosApoliceEntity>();
    for (var apolice : apolices) {
      for (var ilha : apolice.getIlhaIds()) {
        var nova = new DadosApoliceEntity();
        nova.setDadosInstituicao(instituicao);
        nova.setNumApolice(apolice.getNumApolice().trim());
        nova.setDataApolice(apolice.getDataApolice());
        nova.setIlhaId(ilha);
        nova.setEstado(Estado.A.getCode());
        novas.add(nova);
      }
    }
    dadosApoliceRepository.saveAll(novas);
  }

  @Transactional(readOnly = true)
  public DadosInstituicaoResponseDTO obterDadosInstituicaoAtual() {
    return dadosInstituicaoRepository.findFirstByEstadoOrderByIdDesc(Estado.A.getCode())
        .map(this::toResponse)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Active institution data not found"));
  }

  @Transactional(readOnly = true)
  public WrapperListDTO getDetalhesSoat(String soatUuid, Long direcaoId, Integer page, Integer size) {

    var data = soatDetalheRepository.findAllBySoatId(
        soatUuid,
        direcaoId,
        PageRequest.of(page, size)
    );

    var response = new WrapperListDTO();
    PageMapper.fillPagination(data, response);
    response.setContent(data.getContent());
    return response;
  }

  /**
   * Dias e remuneração alterados vão a validação (linha e RH_T_VALIDACAO ficam P); a observação grava
   * logo. Uma linha por validar não aceita novos valores até ser decidida.
   */
  @Transactional
  public void updateDetalhesSoat(List<UpdateDetalheSoatRequestDTO> data) {

    for (var dto : data) {

      var linha = soatDetalheRepository.findByUuidOrThrow(dto.getDetalheSoatId());
      validarAberto(linha.getSoat());
      validarValores(dto);

      if (dto.getObj() != null)
        linha.setObs(StringUtils.hasText(dto.getObj()) ? dto.getObj().trim() : null);

      var diasAtuais = valorOu(linha.getNuTrabMan(), linha.getNuTrabAuto());
      var remuneracaoAtual = valorOu(linha.getVlRemunMan(), linha.getVlRemunAuto());

      var alterado = !Objects.equals(dto.getDiasTrabalho(), diasAtuais)
          || remuneracaoAtual == null
          || dto.getRemuneracao().compareTo(remuneracaoAtual) != 0;

      if (alterado)
        submeterAlteracao(linha, dto, diasAtuais, remuneracaoAtual);

      soatDetalheRepository.save(linha);
    }
  }

  private void submeterAlteracao(SoatDetalheEntity linha, UpdateDetalheSoatRequestDTO dto,
                                 Long diasAtuais, BigDecimal remuneracaoAtual) {

    if (Estado.P.name().equals(linha.getEstado()))
      throw IgrpResponseStatusException.badRequest(
          "O registo de " + linha.getFun().getNome() + " já tem uma alteração por validar.");

    // o "antes" é o valor em vigor: sem valor manual, é o do processamento
    linha.setNuTrabMan(diasAtuais);
    linha.setVlRemunMan(remuneracaoAtual);
    var campos = soatDetalheCampos.get();
    var antes = detalheAlteracoes.capturar(campos, linha);

    linha.setNuTrabMan(dto.getDiasTrabalho());
    linha.setVlRemunMan(dto.getRemuneracao());
    linha.setEstado(Estado.P.name());

    var validacao = new ValidacaoEntity();
    validacao.setTipoAccao(TipoAcao.UPDATE.name());
    validacao.setReferenciaName(Referencia.SOAT.name());
    validacao.setReferenciaId(linha.getId());
    validacao.setReferenciaUuid(toUuid(linha.getUuid()));
    validacao.setEstado(Estado.P);
    validacao.setObs(linha.getObs());
    validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
    validacao.setFunId(linha.getFun());
    validacao = validacaoEntityRepository.save(validacao);

    detalheAlteracoes.congelar(validacao, "RH_T_SOAT_DETALHE", campos, antes,
        detalheAlteracoes.capturar(campos, linha));
  }

  private static void validarValores(UpdateDetalheSoatRequestDTO dto) {
    if (dto.getDiasTrabalho() < 0 || dto.getDiasTrabalho() > DIAS_MES)
      throw IgrpResponseStatusException.badRequest("Os dias de trabalho têm de estar entre 0 e " + DIAS_MES + ".");
    if (dto.getRemuneracao().signum() < 0)
      throw IgrpResponseStatusException.badRequest("A remuneração não pode ser negativa.");
  }

  /** O UUID gerado pela BD (SYS_GUID) pode vir sem hífens, que o {@code UUID.fromString} exige. */
  static UUID toUuid(String valor) {
    return UUID.fromString(valor.length() == 32
        ? valor.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5")
        : valor);
  }

  /** SIM: os valores propostos passam a valer. NAO: a linha volta aos valores anteriores. */
  @Transactional
  public SuccessResponseDTO validarDetalhe(String detalheUuid, EstadoValidacao decisao) {

    if (decisao == EstadoValidacao.CORRIGIR)
      throw IgrpResponseStatusException.badRequest("Decisão inválida: use SIM ou NAO.");

    var linha = soatDetalheRepository.findByUuidOrThrow(detalheUuid);
    validarAberto(linha.getSoat());

    if (!Estado.P.name().equals(linha.getEstado()))
      throw IgrpResponseStatusException.badRequest("O registo não tem alterações por validar.");

    var aprovado = decisao == EstadoValidacao.SIM;

    if (!aprovado) {
      var anteriores = anterioresPorLinha(List.of(linha.getSoat().getId())).get(linha.getId());
      var vigentes = valoresVigentes(linha, anteriores);
      linha.setNuTrabMan(vigentes.dias());
      linha.setVlRemunMan(vigentes.remuneracao());
    }

    linha.setEstado(Estado.A.name());
    soatDetalheRepository.save(linha);

    validacaoEntityRepository.findFirstByReferenciaNameAndReferenciaIdAndEstado(
            Referencia.SOAT.name(), linha.getId(), Estado.P)
        .ifPresent(v -> {
          v.setEstado(aprovado ? Estado.A : Estado.I);
          validacaoEntityRepository.save(v);
        });

    return new SuccessResponseDTO(true, linha.getUuid(),
        aprovado ? "Alteração validada." : "Alteração rejeitada.", List.of());
  }

  record Valores(Long dias, BigDecimal remuneracao) {
  }

  /** Só contam valores validados: numa linha por validar (P) valem os anteriores à alteração. */
  static Valores valoresVigentes(SoatDetalheEntity linha, Map<String, String> anteriores) {
    var dias = valorOu(linha.getNuTrabMan(), linha.getNuTrabAuto());
    var remuneracao = valorOu(linha.getVlRemunMan(), linha.getVlRemunAuto());
    if (!Estado.P.name().equals(linha.getEstado()))
      return new Valores(dias, remuneracao);
    // sem detalhe da alteração não se sabe o anterior: vale o do processamento
    if (anteriores == null)
      return new Valores(linha.getNuTrabAuto(), linha.getVlRemunAuto());
    var diasAntes = anteriores.get(SoatDetalheCampos.DIAS);
    var remuneracaoAntes = anteriores.get(SoatDetalheCampos.REMUNERACAO);
    return new Valores(
        diasAntes != null ? Long.valueOf(diasAntes) : dias,
        remuneracaoAntes != null ? new BigDecimal(remuneracaoAntes) : remuneracao);
  }

  /** Linha do SOAT → (campo alterado → valor anterior), das validações pendentes. */
  private Map<Long, Map<String, String>> anterioresPorLinha(List<Long> soatIds) {
    var resultado = new HashMap<Long, Map<String, String>>();
    validacaoDetalheRepository.findPendentesDeSoat(soatIds).forEach(d ->
        resultado.computeIfAbsent(d.getValidacaoId().getReferenciaId(), k -> new HashMap<>())
            .put(d.getCampo(), d.getValorAnterior()));
    return resultado;
  }

  private Map<Long, BigDecimal> totalPorValidar(List<Long> soatIds) {
    if (soatIds.isEmpty())
      return Map.of();
    var pendentes = soatDetalheRepository.findBySoat_IdInAndEstado(soatIds, Estado.P.name());
    if (pendentes.isEmpty())
      return Map.of();
    var anteriores = anterioresPorLinha(soatIds);
    return pendentes.stream().collect(Collectors.groupingBy(
        d -> d.getSoat().getId(),
        Collectors.reducing(BigDecimal.ZERO,
            d -> valorOu(valoresVigentes(d, anteriores.get(d.getId())).remuneracao(), BigDecimal.ZERO),
            BigDecimal::add)));
  }

  private static <T> T valorOu(T valor, T alternativa) {
    return valor != null ? valor : alternativa;
  }

  @Transactional(readOnly = true)
  public WrapperListDTO getApolices(Integer page, Integer size) {

    var data = dadosApoliceRepository.findApolicesAtivas(PageRequest.of(page, size));

    var response = new WrapperListDTO();
    PageMapper.fillPagination(data, response);
    response.setContent(data.getContent());
    return response;
  }

  @Transactional(readOnly = true)
  public WrapperListDTO getDadosApoliceAtivos(Integer page, Integer size) {

    var data = dadosApoliceRepository.findAllByEstado(
        Estado.A.getCode(),
        PageRequest.of(page, size)
    );

    var response = new WrapperListDTO();
    PageMapper.fillPagination(data, response);
    response.setContent(data.getContent());
    return response;
  }

  @Transactional(readOnly = true)
  public SoatPdfResult gerarFicheiroSoat(String soatUuid, Long dadosApoliceId) {
    var dados = dadosFicheiro(soatUuid, dadosApoliceId);
    return new SoatPdfResult(nomeFicheiro(dados, "pdf"), pdfGenerator.generate("soat", Map.of("soat", dados)));
  }

  @Transactional(readOnly = true)
  public SoatPdfResult gerarExcelSoat(String soatUuid, Long dadosApoliceId) {
    var dados = dadosFicheiro(soatUuid, dadosApoliceId);
    return new SoatPdfResult(nomeFicheiro(dados, "xlsx"), SoatExcelGenerator.gerar(dados));
  }

  private static String nomeFicheiro(SoatPdfDTO dados, String extensao) {
    return "soat-%s-%s.%s".formatted(
        dados.referencia(), dados.numeroApolice().replaceAll("[^A-Za-z0-9_-]+", "-"), extensao);
  }

  private SoatPdfDTO dadosFicheiro(String soatUuid, Long dadosApoliceId) {

    var dadosApolice = dadosApoliceRepository.findById(dadosApoliceId)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Apólice não encontrada: " + dadosApoliceId));
    var dadosInstituicao = dadosApolice.getDadosInstituicao();
    var soat = soatRepository.findByUuidOrThrow(soatUuid);

    var ilhas = dadosApoliceRepository
        .findByNumApoliceAndEstado(dadosApolice.getNumApolice(), dadosApolice.getEstado()).stream()
        .map(DadosApoliceEntity::getIlhaId)
        .collect(Collectors.toSet());

    var anteriores = anterioresPorLinha(List.of(soat.getId()));
    var valoresPorLinha = soatDetalheRepository.findBySoat_Id(soat.getId()).stream()
        .collect(Collectors.toMap(SoatDetalheEntity::getUuid, d -> valoresVigentes(d, anteriores.get(d.getId()))));

    var persons = soatViewEntityRepository.findBySoatUuid(soatUuid).stream()
        .filter(obj -> pertenceAApolice(obj.getIlhaId(), ilhas))
        .sorted(Comparator.comparing(SoatViewEntity::getNome))
        .map(obj -> toPessoa(obj, valoresPorLinha.get(obj.getSoatDetUuid())))
        .toList();

    var annualSalary = persons.stream()
        .map(SoatPdfRowDTO::retribuicaoAnual)
        .filter(Objects::nonNull)
        .reduce(BigDecimal.ZERO, BigDecimal::add);

    return new SoatPdfDTO(
        data(LocalDate.now(ZoneId.systemDefault())),
        YEAR_MONTH_PATTERN_FORMATTER.formatted(soat.getAnoReferente(), soat.getMesReferente()),
        dadosApolice.getNumApolice(),
        data(dadosApolice.getDataApolice()),
        dadosInstituicao.getNome(),
        ofNullable(dadosInstituicao.getNif()).map(Objects::toString).orElse(""),
        dadosInstituicao.getCodCae(),
        dadosInstituicao.getAtividadeEconomica(),
        dadosInstituicao.getNumCertidaoComercial(),
        data(dadosInstituicao.getDataValidade()),
        ofNullable(dadosInstituicao.getTelefone()).map(Objects::toString).orElse(""),
        "", // TODO telemóvel: falta a coluna TELEMOVEL em RH_T_DADOS_INSTITUICAO
        dadosInstituicao.getLocalidade(),
        dadosInstituicao.getEmail(),
        dadosInstituicao.getMorada(),
        ofNullable(dadosInstituicao.getConcelhoId()).map(geografiaEntityRepository::getDescriptionById).orElse(""),
        persons.size(),
        annualSalary,
        persons
    );
  }

  private static SoatPdfRowDTO toPessoa(SoatViewEntity obj, Valores valores) {
    var remuneracao = valores.remuneracao();
    return new SoatPdfRowDTO(
        obj.getNome(),
        obj.getTpDocumento(),
        obj.getNumDocumento(),
        data(obj.getDataValidade()),
        obj.getNif(),
        data(obj.getDataNascimento()),
        obj.getSexo(),
        obj.getSituacao(),
        obj.getCargoCarreira(),
        obj.getEstagiarioAprendiz(),
        horasSemana(valores.dias()),
        "M",
        remuneracao,
        remuneracao == null ? null : remuneracao.multiply(MESES_ANO),
        obj.getColabNoEstrangeiro(),
        obj.getObs()
    );
  }

  /** Quem está no estrangeiro não tem ilha: entra na apólice de Santiago, a da sede (Praia). */
  static boolean pertenceAApolice(Long ilhaDoColaborador, Set<Long> ilhasDaApolice) {
    return ilhasDaApolice.contains(ilhaDoColaborador != null ? ilhaDoColaborador : ILHA_SANTIAGO);
  }

  /** Spec 3.6.3: 44 × dias de trabalho efetivo / 30. */
  static BigDecimal horasSemana(Long dias) {
    return dias == null
        ? null
        : HORAS_SEMANA.multiply(BigDecimal.valueOf(dias))
        .divide(BigDecimal.valueOf(DIAS_MES), 2, RoundingMode.HALF_UP);
  }

  private static String data(LocalDate data) {
    return data == null ? "" : data.format(DATA_FICHEIRO);
  }

  private DadosInstituicaoResponseDTO toResponse(DadosInstituicaoEntity entity) {
    return new DadosInstituicaoResponseDTO(
        entity.getUuid(),
        entity.getNome(),
        entity.getNif(),
        entity.getCodCae(),
        entity.getAtividadeEconomica(),
        entity.getNumCertidaoComercial(),
        entity.getDataValidade(),
        entity.getTelefone(),
        entity.getLocalidade(),
        entity.getEmail(),
        entity.getMorada(),
        entity.getConcelhoId(),
        entity.getEstado(),
        apolicesAtivas()
    );
  }

  private List<ApoliceDTO> apolicesAtivas() {
    var porNumero = new LinkedHashMap<String, ApoliceDTO>();
    dadosApoliceRepository.findByEstadoOrderByNumApoliceAscIlhaIdAsc(Estado.A.getCode()).forEach(a ->
        porNumero.computeIfAbsent(a.getNumApolice(),
                n -> new ApoliceDTO(n, a.getDataApolice(), new ArrayList<>()))
            .getIlhaIds().add(a.getIlhaId()));
    return List.copyOf(porNumero.values());
  }
}
