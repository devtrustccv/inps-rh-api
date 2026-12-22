package cv.inps.rh.funcionario.application.service.historicolaboral;

import cv.inps.rh.funcionario.application.service.detalhe.DossierCampos;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.application.detalhe.DetalheAlteracoes;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.commands.AtualizarRelacaoLaboralCommand;
import cv.inps.rh.funcionario.application.commands.NovaRelacaoLaboralCommand;
import cv.inps.rh.funcionario.application.commands.ValidarRelacaoLaboralCommand;
import cv.inps.rh.funcionario.application.dto.RelacaoLaboralReqDTO;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.application.rules.MovimentoBloqueioRules;
import cv.inps.rh.funcionario.application.service.ReconciliacaoMovimentoVinculoService;
import cv.inps.rh.funcionario.application.service.helper.TipoRelRemPagHelper;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.constants.custom.TipoSalarioVinculo;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.ValidationUtil;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Gestão Laboral — "Novo / Editar Relação Laboral" (spec §1.1).
 *
 * <p>Cada registo cria UM tiprel novo (RH_T_TIPOS_RELACIONAMENTO), pendente de validação (referência
 * GESTAO_LABORAL). O "Tipo Relação Laboral" (multiselect, domínio TIPO_MOV_LABORAL / GESTAO_LABORAL)
 * diz o que muda; só isso gera linhas novas, o resto é herdado do vínculo anterior:</p>
 * <ul>
 *   <li>SITUACAO_LABORAL → nova RH_T_SITUACAO_LABORAL;</li>
 *   <li>ESCALAO / CARGO → nova RH_T_CARREIRA (Tem Carreira = Sim) ou escalão/cargo no próprio tiprel;</li>
 *   <li>DIRECAO / UNIDADE / LOCAL_TRABALHO → nova RH_T_MOBILIDADE;</li>
 *   <li>salário → novo vencimento (RH_T_DEF_REMUNERACOES) e, na validação, os PAG fixos do vínculo em falta
 *       (IUR/INPS/SALL), tudo ligado ao tiprel novo por RH_T_TIPREL_REM_PAG.</li>
 * </ul>
 * <p>TIPO_SITUACAO: o tiprel guarda a lista completa; cada tabela só os tipos que lhe dizem respeito.
 * "Situação Atual" vai para EST_ACT_ADM/FLG_PROCESSA (tiprel e carreira) na validação.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class GestaoRelacaoLaboralService implements EliminacaoRegisto {

  public static final String SITUACAO_LABORAL = "SITUACAO_LABORAL";
  public static final String ESCALAO = "ESCALAO";
  public static final String CARGO = "CARGO";
  public static final String DIRECAO = "DIRECAO";
  public static final String UNIDADE = "UNIDADE";
  public static final String LOCAL_TRABALHO = "LOCAL_TRABALHO";
  /** Ordem canónica (a do ecrã) — usada para gravar o TIPO_SITUACAO sempre igual. */
  public static final List<String> TIPOS = List.of(SITUACAO_LABORAL, ESCALAO, CARGO, DIRECAO, UNIDADE, LOCAL_TRABALHO);
  private static final Set<String> TIPOS_MOBILIDADE = Set.of(DIRECAO, UNIDADE, LOCAL_TRABALHO);
  private static final Set<String> TIPOS_CARREIRA = Set.of(ESCALAO, CARGO);
  private static final String REFERENTE = Referencia.GESTAO_LABORAL.name();
  private static final String MOEDA_DEFAULT = "CVE";

  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final SituacaoLaboralEntityRepository situacaoLaboralEntityRepository;
  private final MobilidadeEntityRepository mobilidadeEntityRepository;
  private final CarreiraEntityRepository carreiraEntityRepository;
  private final DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoEntityRepository;
  private final DefPagamentoEntityRepository defPagamentoEntityRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final ParamVinculoMovimentoEntityRepository paramVinculoMovimentoEntityRepository;
  private final ProcessamentoFuncionarioRepository processamentoFuncionarioRepository;
  private final TipoRelRemPagHelper tipoRelRemPagHelper;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final FuncionarioRules funcionarioRules;
  private final ReconciliacaoMovimentoVinculoService reconciliacaoMovimentoVinculoService;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final MovimentoBloqueioRules movimentoBloqueioRules;
  private final EntityManager entityManager;
  private final DossierCampos dossierCampos;
  private final cv.inps.rh.funcionario.application.service.MobilidadeCampos mobilidadeCampos;
  private final DetalheAlteracoes detalheAlteracoes;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;

  // ===================================================================================== REGISTAR

  public SuccessResponseDTO registar(NovaRelacaoLaboralCommand command) {
    var dto = obrigatorio(command.getRelacaolaboral());
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(
        IdentificadorUnico.from(command.getIdFuncionario()).valor());

    if (Estado.I.equals(funcionario.getEstado()))
      throw IgrpResponseStatusException.badRequest("O colaborador está inativo: não é possível registar a relação laboral.");
    garantirSemPendentes(funcionario);

    var atual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    var tipos = tipos(dto.getTipoRelacaoLaboral());
    if (tipos.isEmpty())
      throw IgrpResponseStatusException.badRequest("Indique o Tipo de Relação Laboral.");
    validarDatas(dto, atual);

    var novo = dadosContratuaisMapper.clone(atual);
    novo.setEstado(Estado.P);
    novo.setEstActAdm(0);
    novo.setTiprelId(atual);
    novo.setFunId(funcionario);
    novo.setUltProc(null);
    novo.setReferente(REFERENTE);
    novo.setTipoSituacao(String.join(",", tipos));
    novo.setDataInicio(dto.getDataInicio());
    novo.setDataFim(dto.getDataFim());
    novo.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    // "Situação Atual" (SIM_NAO_NUMBER) — guardada no FLG_PROCESSA do pendente; na validação passa
    // também ao EST_ACT_ADM (o pendente nunca é o atual antes de validado).
    novo.setFlgProcessa(situacaoAtual(dto));

    var salarioNovo = aplicarTipos(novo, atual, tipos, dto, funcionario, Estado.P);
    novo = tiposRelacionamentoEntityRepository.save(novo);
    if (salarioNovo != null)
      criarVencimento(novo, funcionario, salarioNovo, dto, Estado.P);

    var validacao = new ValidacaoEntity();
    validacao.setTipoAccao(TipoAcao.INSERT.name());
    validacao.setReferenciaName(REFERENTE);
    validacao.setReferenciaId(novo.getId());
    validacao.setReferenciaUuid(novo.getUuid());
    validacao.setTiprelId(novo);
    validacao.setEstado(Estado.P);
    validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
    validacao.setFunId(funcionario);
    validacaoEntityRepository.save(validacao);
    congelarDetalhe(validacao, novo);

    return new SuccessResponseDTO(true, novo.getUuid().toString(),
        "Relação laboral registada para validação.", List.of());
  }

  // ===================================================================================== EDITAR

  /**
   * "Editar Relação Laboral" — só sem processamento salarial. O Tipo de Relação Laboral não muda: só
   * os campos desses tipos (e datas/observação/salário). Pendente (P) ou em correção (C): altera e
   * (C) volta a validação. Já validado (A): a alteração passa por validação (spec) — ver
   * {@link #proporAlteracao}.
   */
  public SuccessResponseDTO atualizar(AtualizarRelacaoLaboralCommand command) {
    var dto = obrigatorio(command.getRelacaolaboral());
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(
        IdentificadorUnico.from(command.getIdFuncionario()).valor());
    var rel = tiposRelacionamentoEntityRepository.findByUuid(UUID.fromString(command.getTiprelUuid()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Relação laboral não encontrada."));
    if (rel.getFunId() == null || !Objects.equals(rel.getFunId().getId(), funcionario.getId()))
      throw IgrpResponseStatusException.badRequest("A relação laboral não pertence ao colaborador.");
    if (rel.getEstado() != Estado.A && rel.getEstado() != Estado.P && rel.getEstado() != Estado.C)
      throw IgrpResponseStatusException.badRequest("Esta relação laboral não pode ser editada.");
    if (processamentoFuncionarioRepository.existsByTiprel_Id(rel.getId()))
      throw IgrpResponseStatusException.badRequest(
          "Não é possível editar a relação laboral: já tem processamento salarial. Use \"Editar Situação Laboral\".");

    if (rel.getEstado() == Estado.A) {
      eliminacaoValidacaoService.garantirSemEliminacaoPendente(rel.getUuid(), Referencia.GESTAO_LABORAL);
      return proporAlteracao(rel, dto, funcionario);
    }

    aplicarEdicao(rel, dto, funcionario);

    String mensagem = "Relação laboral actualizada.";
    ValidacaoEntity validacaoAberta = null;
    if (rel.getEstado() == Estado.C) {
      validacaoAberta = funcionarioRules.reabrirParaValidacao(rel.getUuid(), Referencia.GESTAO_LABORAL);
      rel.setEstado(Estado.P);
      validacaoEntityRepository.save(validacaoAberta);
      mensagem = "Correção reenviada para validação.";
    } else if (rel.getEstado() == Estado.P) {
      validacaoAberta = validacaoDe(rel, Estado.P).orElse(null);
    }
    tiposRelacionamentoEntityRepository.save(rel);
    if (validacaoAberta != null) congelarDetalhe(validacaoAberta, rel);
    return new SuccessResponseDTO(true, rel.getUuid().toString(), mensagem, List.of());
  }

  /**
   * Aplica os dados do formulário a um registo pendente (P/C) — os campos dos seus tipos, datas,
   * observação, situação atual e salário —, com as mesmas regras do registo. Usado ao editar e ao
   * validar com SIM (o validador pode corrigir os campos antes de aprovar).
   */
  private void aplicarEdicao(TiposRelacionamentoEntity rel, RelacaoLaboralReqDTO dto, FuncionarioEntity funcionario) {
    var anterior = rel.getTiprelId();
    var tipos = tiposDoRegisto(rel);
    var dataInicioAntiga = rel.getDataInicio();
    // Pedido de alteração: o "anterior" é o registo substituído; as datas contam a partir do anterior dele.
    validarDatas(dto, eAlteracao(rel) && anterior != null ? anterior.getTiprelId() : anterior);

    var estadoNovas = Estado.P;
    var salarioNovo = editarTipos(rel, anterior, tipos, dto, funcionario, estadoNovas);
    if (!temCarreira(dto)) rel.setCarreiraId(null);

    rel.setDataInicio(dto.getDataInicio());
    rel.setDataFim(dto.getDataFim());
    rel.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    rel.setFlgProcessa(situacaoAtual(dto));
    if (salarioNovo != null) {
      rel.setSalario(salarioNovo);
      rel.setMoeda(moeda(dto));
      editarVencimento(rel, funcionario, salarioNovo, dto, estadoNovas, dataInicioAntiga);
    }
  }

  /**
   * Editar um registo já validado (spec: "esse registo deve passar para validação"). O registo A não é
   * tocado: cria-se um pendente com os dados editados, clonado dele e com TIPREL_ID a apontar para ele,
   * e uma validação UPDATE. NAO: o pendente fica I e o A continua igual. SIM: o pendente substitui o A
   * (que passa a I) — ver {@link #validar}. Só a relação laboral actual pode ser alterada assim: um
   * registo do meio do histórico partia a cadeia de datas dos seguintes.
   */
  private SuccessResponseDTO proporAlteracao(TiposRelacionamentoEntity rel, RelacaoLaboralReqDTO dto,
                                             FuncionarioEntity funcionario) {
    var atual = funcionarioRules.getTipoRelacionamentoAtualOrNull(funcionario.getUuid());
    if (atual == null || !Objects.equals(atual.getId(), rel.getId()))
      throw IgrpResponseStatusException.badRequest(
          "Só a relação laboral atual pode ser editada; para outra alteração use \"Novo Relação Laboral\".");
    garantirSemPendentes(funcionario);
    // A alteração substitui a relação atual: com NÃO o colaborador ficava sem relação atual.
    if (situacaoAtual(dto) == 0)
      throw IgrpResponseStatusException.badRequest(
          "A relação laboral atual não pode passar a Situação Atual = Não; para lançar histórico use \"Novo Relação Laboral\".");

    var tipos = tiposDoRegisto(rel);
    validarDatas(dto, rel.getTiprelId());

    var novo = dadosContratuaisMapper.clone(rel);
    novo.setEstado(Estado.P);
    novo.setEstActAdm(0);
    novo.setTiprelId(rel);
    novo.setFunId(funcionario);
    novo.setUltProc(null);
    novo.setReferente(REFERENTE);
    novo.setTipoSituacao(rel.getTipoSituacao());
    novo.setDataInicio(dto.getDataInicio());
    novo.setDataFim(dto.getDataFim());
    novo.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
    novo.setFlgProcessa(situacaoAtual(dto));

    var salarioNovo = aplicarTipos(novo, rel, tipos, dto, funcionario, Estado.P);
    novo = tiposRelacionamentoEntityRepository.save(novo);
    if (salarioNovo != null)
      criarVencimento(novo, funcionario, salarioNovo, dto, Estado.P);

    var validacao = new ValidacaoEntity();
    validacao.setTipoAccao(TipoAcao.UPDATE.name());
    validacao.setReferenciaName(REFERENTE);
    validacao.setReferenciaId(novo.getId());
    validacao.setReferenciaUuid(novo.getUuid());
    validacao.setTiprelId(novo);
    validacao.setEstado(Estado.P);
    validacao.setUuid(UuidCreator.getTimeOrderedEpoch());
    validacao.setFunId(funcionario);
    validacaoEntityRepository.save(validacao);
    congelarDetalhe(validacao, novo);

    return new SuccessResponseDTO(true, novo.getUuid().toString(),
        "Alteração da relação laboral registada para validação.", List.of());
  }

  /** Um registo ou um pedido de alteração por validar/corrigir bloqueia outro. */
  private void garantirSemPendentes(FuncionarioEntity funcionario) {
    var uuid = funcionario.getUuid();
    for (var acao : List.of(TipoAcao.INSERT, TipoAcao.UPDATE))
      if (funcionarioRules.temValidacaoPendente(uuid, acao, Referencia.GESTAO_LABORAL)
          || funcionarioRules.temValidacaoPorCorrigir(uuid, acao, Referencia.GESTAO_LABORAL))
        throw IgrpResponseStatusException.conflict("Existe uma relação laboral por validar ou por corrigir.");
    funcionarioRules.garantirSemAcaoLaboralPendente(uuid, Referencia.GESTAO_LABORAL);
  }

  private java.util.Optional<ValidacaoEntity> validacaoDe(TiposRelacionamentoEntity rel, Estado estado) {
    return funcionarioRules.getValidacaoByReferenciaUuid(rel.getUuid(), estado, TipoAcao.INSERT, Referencia.GESTAO_LABORAL)
        .or(() -> funcionarioRules.getValidacaoByReferenciaUuid(rel.getUuid(), estado, TipoAcao.UPDATE, Referencia.GESTAO_LABORAL));
  }

  /** O registo é um pedido de alteração de um registo já validado (e não um registo novo). */
  private boolean eAlteracao(TiposRelacionamentoEntity rel) {
    return validacaoDe(rel, Estado.P).or(() -> validacaoDe(rel, Estado.C))
        .map(v -> TipoAcao.UPDATE.name().equals(v.getTipoAccao()))
        .orElse(false);
  }

  /**
   * Uma linha do registo substituído/anterior que comece já na nova data (ou depois) não tem véspera
   * onde fechar: passa a I. As que começaram antes fecham na véspera.
   */
  private static boolean comecaEmOuDepois(LocalDate inicio, LocalDate dataEfetiva) {
    return inicio != null && !inicio.isBefore(dataEfetiva);
  }

  // ===================================================================================== VALIDAR

  public SuccessResponseDTO validar(ValidarRelacaoLaboralCommand command) {
    var dto = command.getRelacaolaboral();
    var decisao = dto != null ? dto.getValidar() : null;
    if (decisao == null)
      throw IgrpResponseStatusException.badRequest("A decisão de validação (SIM, NAO ou CORRIGIR) é obrigatória.");

    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(
        IdentificadorUnico.from(command.getIdFuncionario()).valor());
    var pendente = tiposRelacionamentoEntityRepository.findByUuid(UUID.fromString(command.getTiprelUuid()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Relação laboral não encontrada."));
    if (pendente.getFunId() == null || !Objects.equals(pendente.getFunId().getId(), funcionario.getId()))
      throw IgrpResponseStatusException.badRequest("A relação laboral não pertence ao colaborador.");

    if (EstadoValidacao.CORRIGIR.equals(decisao)) {
      var validacaoC = funcionarioRules.devolverParaCorrecao(pendente.getUuid(), pendente.getEstado(), Referencia.GESTAO_LABORAL);
      pendente.setEstado(Estado.C);
      tiposRelacionamentoEntityRepository.save(pendente);
      validacaoEntityRepository.save(validacaoC);
      return new SuccessResponseDTO(true, pendente.getUuid().toString(), "Devolvido para correção.", List.of());
    }

    if (pendente.getEstado() != Estado.P)
      throw IgrpResponseStatusException.badRequest("Esta relação laboral não está pendente de validação.");
    var validacao = validacaoDe(pendente, Estado.P).orElse(null);
    // Pedido de alteração: o pendente substitui o registo de onde foi clonado (o TIPREL_ID dele).
    boolean alteracao = validacao != null && TipoAcao.UPDATE.name().equals(validacao.getTipoAccao());

    // SIM: na validação os campos são editáveis com as regras do registo; grava-se o que o validador
    // deixou no formulário antes de aprovar (sem dados do formulário — só a decisão — fica como está).
    if (EstadoValidacao.SIM.equals(decisao) && dto.getDataInicio() != null) {
      aplicarEdicao(pendente, dto, funcionario);
      tiposRelacionamentoEntityRepository.save(pendente);
      if (validacao != null) congelarDetalhe(validacao, pendente);
    }

    var sit = pendente.getSituacLaboralId();
    var mob = pendente.getMobId();
    var carreira = pendente.getCarreiraId();
    boolean sitNova = sit != null && sit.getEstado() == Estado.P;
    boolean mobNova = mob != null && mob.getEstado() == Estado.P;
    boolean carreiraNova = carreira != null && carreira.getEstado() == Estado.P;
    var remPendentes = funcionarioRules.getRemuneracoesAssociadosPendentes(pendente.getId());

    if (!EstadoValidacao.SIM.equals(decisao)) {
      pendente.setEstado(Estado.I);
      pendente.setObs("Não Validado");
      tiposRelacionamentoEntityRepository.save(pendente);
      if (sitNova) { sit.setEstado(Estado.I); situacaoLaboralEntityRepository.save(sit); }
      if (mobNova) { mob.setEstado(Estado.I); mobilidadeEntityRepository.save(mob); }
      if (carreiraNova) { carreira.setEstado(Estado.I); carreiraEntityRepository.save(carreira); }
      remPendentes.forEach(r -> { r.setEstado(Estado.I); definicaoRemuneracaoEntityRepository.save(r); });
      if (validacao != null) { validacao.setEstado(Estado.I); validacaoEntityRepository.save(validacao); }
      return new SuccessResponseDTO(true, pendente.getUuid().toString(), "Relação laboral rejeitada.", List.of());
    }

    // === Aprovado ===
    var dataEfetiva = pendente.getDataInicio() != null ? pendente.getDataInicio() : LocalDate.now();
    int est = Integer.valueOf(1).equals(pendente.getFlgProcessa()) ? 1 : 0;
    // FLG_PROCESSA: a Situação Atual, mas uma situação sem remuneração não processa.
    int flg = est;
    if (sitNova && sit.getSituacaoLaboralId() != null
        && Integer.valueOf(0).equals(sit.getSituacaoLaboralId().getFlgRemuneracao()))
      flg = 0;

    var atual = alteracao ? pendente.getTiprelId()
        : funcionarioRules.getTipoRelacionamentoAtualOrNull(funcionario.getUuid());
    boolean substitui = (alteracao || est == 1) && atual != null && !Objects.equals(atual.getId(), pendente.getId());
    var contrato = pendente.getContrVinculoId();

    if (substitui) {
      var fimAnterior = dataEfetiva.minusDays(1);
      // Vencimento: se há um novo, fecha-se o antigo (por DATA_FIM, mantendo 'A') e não transita.
      var salariosFechados = new HashSet<Long>();
      List<DefPagamentoEntity> novosPag = List.of();
      if (!remPendentes.isEmpty()) {
        Long salarioTmId = salarioTmIdDoContrato(contrato);
        funcionarioRules.getRemuneracoesAssociadosAtivos(atual.getId()).stream()
            .filter(r -> salarioTmId != null && r.getTmId() != null && Objects.equals(r.getTmId().getId(), salarioTmId))
            .forEach(r -> {
              if (comecaEmOuDepois(r.getDataInicio(), dataEfetiva)) r.setEstado(Estado.I);
              else r.setDataFim(fimAnterior);
              definicaoRemuneracaoEntityRepository.save(r);
              salariosFechados.add(r.getId());
            });
        // PAG fixos do vínculo (IUR/INPS/SALL) que o colaborador ainda não tenha.
        novosPag = reconciliacaoMovimentoVinculoService.criarPagamentosFixosEmFalta(
            funcionario, contrato, dataEfetiva, pendente.getDataFim(), REFERENTE);
        novosPag.forEach(defPagamentoEntityRepository::save);
      }
      tipoRelRemPagHelper.transferirParaNovoTipoRelacionamento(atual, pendente,
          List.of(), novosPag, salariosFechados, Collections.emptySet());

      atual.setEstActAdm(0);
      atual.setFlgProcessa(0);
      if (alteracao) {
        // Substituído: sai do histórico (I) e o pendente herda o lugar dele na cadeia.
        atual.setEstado(Estado.I);
        var antesDoSubstituido = atual.getTiprelId();
        pendente.setTiprelId(antesDoSubstituido);
        if (antesDoSubstituido != null && atual.getDataInicio() != null
            && Objects.equals(antesDoSubstituido.getDataFim(), atual.getDataInicio().minusDays(1))) {
          antesDoSubstituido.setDataFim(fimAnterior);
          tiposRelacionamentoEntityRepository.save(antesDoSubstituido);
        }
      } else {
        atual.setDataFim(fimAnterior);
      }
      tiposRelacionamentoEntityRepository.save(atual);

      // Só uma carreira com o último vínculo: a anterior deixa de ser a atual/processada.
      var carreiraAnterior = atual.getCarreiraId();
      if (carreiraAnterior != null && (carreira == null || !Objects.equals(carreiraAnterior.getId(), carreira.getId()))) {
        carreiraAnterior.setFlgProcessa(0);
        carreiraAnterior.setEstActAdm(0);
        if (carreiraNova && comecaEmOuDepois(carreiraAnterior.getDataInicio(), dataEfetiva)) carreiraAnterior.setEstado(Estado.I);
        else if (carreiraNova && terminaDepois(carreiraAnterior.getDataFim(), fimAnterior)) carreiraAnterior.setDataFim(fimAnterior);
        carreiraEntityRepository.save(carreiraAnterior);
      }
      // Um só registo de mobilidade ativo (regra da mobilidade).
      if (mobNova) {
        for (var ativa : mobilidadeEntityRepository.findAllByFunIdAndEstado(funcionario, Estado.A)) {
          if (Objects.equals(ativa.getId(), mob.getId())) continue;
          if (!comecaEmOuDepois(ativa.getDataInicio(), dataEfetiva)) ativa.setDataFim(fimAnterior);
          ativa.setEstado(Estado.I);
          mobilidadeEntityRepository.save(ativa);
        }
      }
      // A situação anterior termina na véspera da nova.
      var sitAnterior = atual.getSituacLaboralId();
      if (sitNova && sitAnterior != null && !Objects.equals(sitAnterior.getId(), sit.getId())) {
        if (alteracao && comecaEmOuDepois(sitAnterior.getDataInicio(), dataEfetiva)) {
          sitAnterior.setEstado(Estado.I);
          situacaoLaboralEntityRepository.save(sitAnterior);
        } else if (terminaDepois(sitAnterior.getDataFim(), fimAnterior)) {
          sitAnterior.setDataFim(fimAnterior);
          situacaoLaboralEntityRepository.save(sitAnterior);
        }
      }
    }

    // Spec: Situação Atual = SIM → qualquer carreira do colaborador com FLG_PROCESSA=1 e EST_ACT_ADM=1
    // passa a 0 (só uma carreira com o último vínculo). Antes só se fechava a do registo anterior, e
    // falhava quando o último vínculo não tinha carreira mas uma antiga continuava a 1.
    if (est == 1) {
      for (var outra : carreiraEntityRepository.findAllByContrVinculoIdFunIdAndFlgProcessaAndEstActAdm(funcionario, 1, 1)) {
        if (carreira != null && Objects.equals(outra.getId(), carreira.getId())) continue;
        outra.setFlgProcessa(0);
        outra.setEstActAdm(0);
        carreiraEntityRepository.save(outra);
      }
    }

    if (sitNova) { sit.setEstado(Estado.A); situacaoLaboralEntityRepository.save(sit); }
    // Histórico (NÃO): a mobilidade fica como as fechadas (I com data fim) — só uma mobilidade ativa.
    if (mobNova) { mob.setEstado(est == 0 && !substitui ? Estado.I : Estado.A); mobilidadeEntityRepository.save(mob); }
    if (carreiraNova) {
      carreira.setEstado(Estado.A);
      carreira.setEstActAdm(est);
      carreira.setFlgProcessa(est);
      carreiraEntityRepository.save(carreira);
    }
    remPendentes.forEach(r -> { r.setEstado(Estado.A); definicaoRemuneracaoEntityRepository.save(r); });

    pendente.setEstado(Estado.A);
    pendente.setEstActAdm(est);
    pendente.setFlgProcessa(flg);
    tiposRelacionamentoEntityRepository.save(pendente);

    if (validacao != null) { validacao.setEstado(Estado.A); validacaoEntityRepository.save(validacao); }

    if (dto != null && StringUtils.hasText(dto.getTipoOrdemServico())) {
      var nome = funcionario.getNome() != null ? funcionario.getNome() : "";
      ordemServicoWriteService.criar(funcionario, pendente, dto.getTipoOrdemServico(), validacao,
          "Gestão laboral do colaborador - " + nome);
    }
    funcionarioEntityRepository.save(funcionario);
    return new SuccessResponseDTO(true, pendente.getUuid().toString(), "Relação laboral validada.", List.of());
  }

  // ===================================================================================== ELIMINAR

  private static final Set<Estado> ESTADOS_VIVOS = Set.of(Estado.A, Estado.P, Estado.C);

  /**
   * "Eliminar Situação Laboral" (folha de transações): só sem processamento salarial.
   *
   * <ul>
   *   <li>Pendente (P) ou em correção (C) — registo ou pedido de alteração por validar: elimina-se
   *   logo (E), com as linhas novas que criou e a validação.</li>
   *   <li>Ativo (A): só um registo de histórico — não é a relação atual e não tem nada registado por
   *   cima. Esse, ao ser validado, não fechou nem transferiu nada, por isso sai sem deixar rasto. Passa
   *   por validação (pedido de eliminação). A relação atual corrige-se com Editar.</li>
   * </ul>
   */
  public SuccessResponseDTO eliminar(String idFuncionario, String tiprelUuid) {
    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(IdentificadorUnico.from(idFuncionario).valor());
    var rel = tiposRelacionamentoEntityRepository.findByUuid(IdentificadorUnico.from(tiprelUuid).valor())
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Relação laboral não encontrada."));
    if (rel.getFunId() == null || !Objects.equals(rel.getFunId().getId(), funcionario.getId()))
      throw IgrpResponseStatusException.badRequest("A relação laboral não pertence ao colaborador.");
    if (!REFERENTE.equals(rel.getReferente()))
      throw IgrpResponseStatusException.badRequest(
          "Esta relação laboral vem do contrato ou da carreira: elimine-a na Gestão Contratual ou na Gestão de Carreira.");

    if (rel.getEstado() == Estado.P || rel.getEstado() == Estado.C) {
      eliminarPorValidar(rel);
      return new SuccessResponseDTO(true, rel.getUuid().toString(), "Relação laboral eliminada.", List.of());
    }
    if (rel.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Esta relação laboral já não está ativa e não pode ser eliminada.");

    garantirEliminavel(rel);
    eliminacaoValidacaoService.pedir(funcionario, rel, Referencia.GESTAO_LABORAL, rel.getId(), rel.getUuid(),
        DossierCampos.T_TIPREL, dossierCampos.escalao(), rel);
    return new SuccessResponseDTO(true, rel.getUuid().toString(),
        "Pedido de eliminação enviado para validação.", List.of());
  }

  @Override
  public Referencia referencia() {
    return Referencia.GESTAO_LABORAL;
  }

  /** Eliminação aprovada pelo validador: o registo de histórico e as linhas que só ele usa passam a E. */
  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    var rel = tiposRelacionamentoEntityRepository.findByUuid(referenciaUuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Relação laboral não encontrada."));
    if (rel.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Esta relação laboral já não está ativa e não pode ser eliminada.");
    garantirEliminavel(rel);

    // Só sai o que nenhuma outra relação laboral usa (a anterior, ou uma feita a seguir, mesmo inativa).
    var sit = rel.getSituacLaboralId();
    if (sit != null && !tiposRelacionamentoEntityRepository
        .existsBySituacLaboralId_IdAndIdNotAndEstadoNot(sit.getId(), rel.getId(), Estado.E)) {
      sit.setEstado(Estado.E);
      situacaoLaboralEntityRepository.save(sit);
    }
    var mob = rel.getMobId();
    if (mob != null && !tiposRelacionamentoEntityRepository
        .existsByMobId_IdAndIdNotAndEstadoNot(mob.getId(), rel.getId(), Estado.E)) {
      mob.setEstado(Estado.E);
      mobilidadeEntityRepository.save(mob);
    }
    var carreira = rel.getCarreiraId();
    if (carreira != null && !tiposRelacionamentoEntityRepository
        .existsByCarreiraId_IdAndIdNotAndEstadoNot(carreira.getId(), rel.getId(), Estado.E)) {
      carreira.setEstado(Estado.E);
      carreiraEntityRepository.save(carreira);
    }
    funcionarioRules.getRemuneracoesAssociados(rel.getId()).stream()
        .filter(r -> ESTADOS_VIVOS.contains(r.getEstado()))
        .forEach(r -> { r.setEstado(Estado.E); definicaoRemuneracaoEntityRepository.save(r); });

    rel.setEstado(Estado.E);
    rel.setEstActAdm(0);
    rel.setFlgProcessa(0);
    tiposRelacionamentoEntityRepository.save(rel);
  }

  /** Registo ou pedido de alteração ainda por validar: sai com as linhas novas (P/C) que criou. */
  private void eliminarPorValidar(TiposRelacionamentoEntity rel) {
    var sit = rel.getSituacLaboralId();
    if (sit != null && (sit.getEstado() == Estado.P || sit.getEstado() == Estado.C)) {
      sit.setEstado(Estado.E);
      situacaoLaboralEntityRepository.save(sit);
    }
    var mob = rel.getMobId();
    if (mob != null && (mob.getEstado() == Estado.P || mob.getEstado() == Estado.C)) {
      mob.setEstado(Estado.E);
      mobilidadeEntityRepository.save(mob);
    }
    var carreira = rel.getCarreiraId();
    if (carreira != null && (carreira.getEstado() == Estado.P || carreira.getEstado() == Estado.C)) {
      carreira.setEstado(Estado.E);
      carreiraEntityRepository.save(carreira);
    }
    funcionarioRules.getRemuneracoesAssociados(rel.getId()).stream()
        .filter(r -> r.getEstado() == Estado.P || r.getEstado() == Estado.C)
        .forEach(r -> { r.setEstado(Estado.E); definicaoRemuneracaoEntityRepository.save(r); });
    for (var estado : List.of(Estado.P, Estado.C))
      validacaoDe(rel, estado).ifPresent(v -> { v.setEstado(Estado.E); validacaoEntityRepository.save(v); });
    rel.setEstado(Estado.E);
    rel.setEstActAdm(0);
    tiposRelacionamentoEntityRepository.save(rel);
  }

  private void garantirEliminavel(TiposRelacionamentoEntity rel) {
    if (processamentoFuncionarioRepository.existsByTiprel_Id(rel.getId()))
      throw IgrpResponseStatusException.badRequest(
          "Esta relação laboral já tem processamento salarial e não pode ser eliminada.");
    if (Integer.valueOf(1).equals(rel.getEstActAdm()))
      throw IgrpResponseStatusException.badRequest(
          "É a relação laboral atual: não pode ser eliminada. Para a corrigir use Editar (passa por validação).");
    if (tiposRelacionamentoEntityRepository.existsByTiprelId_IdAndEstadoIn(rel.getId(), ESTADOS_VIVOS))
      throw IgrpResponseStatusException.badRequest(
          "Há registos da relação laboral feitos a seguir a este: não pode ser eliminado.");
    boolean movimentoProcessado = funcionarioRules.getRemuneracoesAssociados(rel.getId()).stream()
        .anyMatch(r -> ESTADOS_VIVOS.contains(r.getEstado()) && r.getDataUltimoProc() != null);
    if (movimentoProcessado)
      throw IgrpResponseStatusException.badRequest(
          "O vencimento desta relação laboral já foi processado em folha: não pode ser eliminada.");
  }

  // ============================================================================ DETALHE DE ALTERAÇÕES

  /**
   * Grelha "Detalhe de alterações" do validador: relação laboral anterior → pendente, como na
   * alteração de escalão. O "antes" é o tiprel predecessor (linha estável), por isso não há captura
   * prévia. Situação, mobilidade e carreira só entram quando o registo criou linha própria.
   */
  private void congelarDetalhe(ValidacaoEntity validacao, TiposRelacionamentoEntity rel) {
    var anterior = rel.getTiprelId();
    var tiprel = dossierCampos.escalao();
    detalheAlteracoes.congelar(validacao, DossierCampos.T_TIPREL, tiprel,
        detalheAlteracoes.capturar(tiprel, anterior), detalheAlteracoes.capturar(tiprel, rel));
    var sitAntes = anterior != null ? anterior.getSituacLaboralId() : null;
    if (rel.getSituacLaboralId() != null && rel.getSituacLaboralId() != sitAntes) {
      var c = dossierCampos.situacaoLaboral();
      detalheAlteracoes.congelar(validacao, DossierCampos.T_SITUACAO_LABORAL, c,
          detalheAlteracoes.capturar(c, sitAntes), detalheAlteracoes.capturar(c, rel.getSituacLaboralId()));
    }
    var mobAntes = anterior != null ? anterior.getMobId() : null;
    if (rel.getMobId() != null && rel.getMobId() != mobAntes) {
      var c = mobilidadeCampos.get();
      detalheAlteracoes.congelar(validacao, "RH_T_MOBILIDADE", c,
          detalheAlteracoes.capturar(c, mobAntes), detalheAlteracoes.capturar(c, rel.getMobId()));
    }
    var carAntes = anterior != null ? anterior.getCarreiraId() : null;
    if (rel.getCarreiraId() != null && rel.getCarreiraId() != carAntes) {
      var c = dossierCampos.carreira();
      detalheAlteracoes.congelar(validacao, DossierCampos.T_CARREIRA, c,
          detalheAlteracoes.capturar(c, carAntes), detalheAlteracoes.capturar(c, rel.getCarreiraId()));
    }
  }

  // ===================================================================================== TIPOS

  /**
   * Cria as linhas dos tipos escolhidos e liga-as ao tiprel novo (as restantes vêm do clone do
   * anterior). Devolve o salário novo (ou null se não houver vencimento a criar).
   */
  private BigDecimal aplicarTipos(TiposRelacionamentoEntity novo, TiposRelacionamentoEntity base, Set<String> tipos,
                                  RelacaoLaboralReqDTO dto, FuncionarioEntity funcionario, Estado estado) {
    if (tipos.contains(SITUACAO_LABORAL)) {
      var sit = novaSituacao(base, estado);
      preencherSituacao(sit, dto);
      situacaoLaboralEntityRepository.save(sit);
      novo.setSituacLaboralId(sit);
    }

    var tiposMob = filtrar(tipos, TIPOS_MOBILIDADE);
    if (!tiposMob.isEmpty()) {
      var anterior = base.getMobId();
      var mob = new MobilidadeEntity();
      mob.setUuid(UuidCreator.getTimeOrderedEpoch());
      mob.setEstado(estado);
      mob.setFunId(funcionario);
      mob.setMobId(anterior);
      if (anterior != null) {
        mob.setInstidId(anterior.getInstidId());
        mob.setSecaoId(anterior.getSecaoId());
        mob.setLocalTrabId(anterior.getLocalTrabId());
      }
      preencherMobilidade(mob, tiposMob, dto);
      mobilidadeEntityRepository.save(mob);
      novo.setMobId(mob);
    }

    // Spec: "Tem Carreira" = Não → CARREIRA_ID fica vazio (o clone herdava a carreira do anterior).
    if (!temCarreira(dto)) novo.setCarreiraId(null);

    var tiposCarr = filtrar(tipos, TIPOS_CARREIRA);
    if (tiposCarr.isEmpty()) return null;

    var contrato = base.getContrVinculoId();
    var vinculo = contrato != null ? contrato.getVinculoId() : null;
    garantirRegrasVinculo(vinculo, tiposCarr, dto);

    var carreiraBase = base.getCarreiraId();
    ParamEscalaoEntity escalao = tiposCarr.contains(ESCALAO)
        ? ref(ParamEscalaoEntity.class, dto.getEscalao(), "Indique o escalão.")
        : (carreiraBase != null ? carreiraBase.getEscalaoId() : base.getEscalaoId());
    ParamCargoEntity cargo = tiposCarr.contains(CARGO)
        ? ref(ParamCargoEntity.class, dto.getCargo(), "Indique o cargo.")
        : (carreiraBase != null ? carreiraBase.getCargoId() : base.getCargoId());
    var salario = salario(vinculo, tiposCarr, escalao, dto);

    if (temCarreira(dto)) {
      var c = new CarreiraEntity();
      c.setUuid(UuidCreator.getTimeOrderedEpoch());
      c.setEstado(estado);
      c.setContrVinculoId(contrato);
      c.setEstActAdm(0);
      c.setFlgProcessa(situacaoAtual(dto));
      preencherCarreira(c, carreiraBase, escalao, cargo, salario, base, tiposCarr, dto);
      carreiraEntityRepository.save(c);
      novo.setCarreiraId(c);
      novo.setEscalaoId(null);
      novo.setCargoId(cargo);
      novo.setSalario(c.getSalario());
    } else {
      // Vínculo sem carreira: escalão/cargo ficam no próprio tiprel.
      novo.setCarreiraId(null);
      novo.setEscalaoId(escalao);
      novo.setCargoId(cargo);
      if (salario != null) novo.setSalario(salario);
    }
    if (salario != null) novo.setMoeda(moeda(dto));
    return salario;
  }

  /** Edição: altera as linhas que ESTE registo criou; as herdadas do anterior dão lugar a novas. */
  private BigDecimal editarTipos(TiposRelacionamentoEntity rel, TiposRelacionamentoEntity anterior, Set<String> tipos,
                                 RelacaoLaboralReqDTO dto, FuncionarioEntity funcionario, Estado estadoNovas) {
    if (tipos.contains(SITUACAO_LABORAL)) {
      var sit = rel.getSituacLaboralId();
      if (!propria(sit, anterior != null ? anterior.getSituacLaboralId() : null)) {
        sit = novaSituacao(rel, estadoNovas);
        rel.setSituacLaboralId(sit);
      }
      preencherSituacao(sit, dto);
      situacaoLaboralEntityRepository.save(sit);
    }

    var tiposMob = filtrar(tipos, TIPOS_MOBILIDADE);
    if (!tiposMob.isEmpty()) {
      var mob = rel.getMobId();
      if (!propria(mob, anterior != null ? anterior.getMobId() : null)) {
        var herdada = mob;
        mob = new MobilidadeEntity();
        mob.setUuid(UuidCreator.getTimeOrderedEpoch());
        mob.setEstado(estadoNovas);
        mob.setFunId(funcionario);
        mob.setMobId(herdada);
        if (herdada != null) {
          mob.setInstidId(herdada.getInstidId());
          mob.setSecaoId(herdada.getSecaoId());
          mob.setLocalTrabId(herdada.getLocalTrabId());
        }
        rel.setMobId(mob);
      }
      preencherMobilidade(mob, tiposMob, dto);
      mobilidadeEntityRepository.save(mob);
    }

    var tiposCarr = filtrar(tipos, TIPOS_CARREIRA);
    if (tiposCarr.isEmpty()) return null;

    var contrato = rel.getContrVinculoId();
    var vinculo = contrato != null ? contrato.getVinculoId() : null;
    garantirRegrasVinculo(vinculo, tiposCarr, dto);

    var carreira = rel.getCarreiraId();
    var carreiraAnterior = anterior != null ? anterior.getCarreiraId() : null;
    ParamEscalaoEntity escalao = tiposCarr.contains(ESCALAO)
        ? ref(ParamEscalaoEntity.class, dto.getEscalao(), "Indique o escalão.")
        : (carreira != null ? carreira.getEscalaoId() : rel.getEscalaoId());
    ParamCargoEntity cargo = tiposCarr.contains(CARGO)
        ? ref(ParamCargoEntity.class, dto.getCargo(), "Indique o cargo.")
        : (carreira != null ? carreira.getCargoId() : rel.getCargoId());
    var salario = salario(vinculo, tiposCarr, escalao, dto);

    if (carreira != null && propria(carreira, carreiraAnterior)) {
      preencherCarreira(carreira, carreiraAnterior, escalao, cargo, salario, rel, tiposCarr, dto);
      carreiraEntityRepository.save(carreira);
      rel.setCargoId(cargo);
      rel.setSalario(carreira.getSalario());
    } else {
      rel.setEscalaoId(carreira != null ? null : escalao);
      rel.setCargoId(cargo);
      if (salario != null) rel.setSalario(salario);
    }
    return salario;
  }

  /** Sem data fim ou a terminar depois da véspera do novo registo: fecha-se na véspera. */
  private static boolean terminaDepois(LocalDate dataFim, LocalDate fimAnterior) {
    return dataFim == null || dataFim.isAfter(fimAnterior);
  }

  private SituacaoLaboralEntity novaSituacao(TiposRelacionamentoEntity base, Estado estado) {
    var sit = new SituacaoLaboralEntity();
    sit.setUuid(IdentificadorUnico.create().valor());
    sit.setEstado(estado);
    sit.setContrVinculoId(base.getContrVinculoId());
    return sit;
  }

  private void preencherSituacao(SituacaoLaboralEntity sit, RelacaoLaboralReqDTO dto) {
    sit.setSituacaoLaboralId(ref(ParamSituacaoEntity.class, dto.getSituacaoLaboral(), "Indique a situação laboral."));
    ParamSituacaoDetalheEntity motivo = null;
    var motivoTxt = ValidationUtil.trimToNull(dto.getMotivo());
    if (motivoTxt != null && motivoTxt.chars().allMatch(Character::isDigit))
      motivo = ValidationUtil.ref(entityManager, ParamSituacaoDetalheEntity.class, Long.parseLong(motivoTxt));
    sit.setMotivoSitLabId(motivo);
    sit.setTipoSituacao(SITUACAO_LABORAL);
    sit.setDataInicio(dto.getDataInicio());
    sit.setDataFim(dto.getDataFim());
    sit.setObs(ValidationUtil.trimToNull(dto.getObservacao()));
  }

  private void preencherMobilidade(MobilidadeEntity mob, Set<String> tiposMob, RelacaoLaboralReqDTO dto) {
    if (tiposMob.contains(DIRECAO)) {
      mob.setInstidId(ref(DirecaoEntity.class, dto.getDirecao(), "Indique a direção."));
      // Nova direção: a unidade é a indicada (pode ficar vazia) — a anterior pertencia a outra direção.
      mob.setSecaoId(dto.getSecao() != null ? ValidationUtil.ref(entityManager, SecaoEntity.class, dto.getSecao()) : null);
    }
    if (tiposMob.contains(UNIDADE))
      mob.setSecaoId(ref(SecaoEntity.class, dto.getSecao(), "Indique a unidade."));
    if (tiposMob.contains(LOCAL_TRABALHO))
      mob.setLocalTrabId(ref(ParamLocalTrabEntity.class, dto.getLocalTrabalho(), "Indique o local de trabalho."));
    mob.setTipoSituacao(String.join(",", tiposMob));
    mob.setObs(ValidationUtil.trimToNull(dto.getObservacao()) != null ? ValidationUtil.trimToNull(dto.getObservacao()) : REFERENTE);
    mob.setDataInicio(dto.getDataInicio());
    mob.setDataFim(dto.getDataFim());
  }

  private void preencherCarreira(CarreiraEntity c, CarreiraEntity carreiraBase, ParamEscalaoEntity escalao,
                                 ParamCargoEntity cargo, BigDecimal salario, TiposRelacionamentoEntity base,
                                 Set<String> tiposCarr, RelacaoLaboralReqDTO dto) {
    var escolhida = dto.getCarreira() != null
        ? ValidationUtil.ref(entityManager, ParamCarreiraEntity.class, dto.getCarreira()) : null;
    // Outra Carreira escolhida só com CARGO: o escalão (e a categoria) herdados são da carreira antiga e
    // não transitam — antes a carreira escolhida era ignorada e ficava a do escalão herdado.
    boolean mudouCarreira = !tiposCarr.contains(ESCALAO) && escolhida != null && escalao != null
        && escalao.getParamCarrId() != null && !Objects.equals(escalao.getParamCarrId().getId(), escolhida.getId());
    if (mudouCarreira) escalao = null;
    c.setEscalaoId(escalao);
    c.setCargoId(cargo);
    ParamCarreiraEntity carrPccs = escalao != null && escalao.getParamCarrId() != null ? escalao.getParamCarrId()
        : (escolhida != null ? escolhida : (carreiraBase != null ? carreiraBase.getCarrPccsId() : null));
    c.setCarrPccsId(carrPccs);
    c.setCategoriaId(escalao != null && escalao.getParamCategoriaId() != null ? escalao.getParamCategoriaId()
        : (!mudouCarreira && carreiraBase != null ? carreiraBase.getCategoriaId() : null));
    // SALARIO é NOT NULL na carreira: sem salário novo, mantém o da carreira/vínculo anterior.
    var valor = salario != null ? salario
        : carreiraBase != null && carreiraBase.getSalario() != null ? carreiraBase.getSalario()
        : base.getSalario() != null ? base.getSalario() : BigDecimal.ZERO;
    c.setSalario(valor);
    c.setTipoSituacao(String.join(",", tiposCarr));
    c.setObs(ValidationUtil.trimToNull(dto.getObservacao()) != null ? ValidationUtil.trimToNull(dto.getObservacao()) : REFERENTE);
    c.setDataInicio(dto.getDataInicio());
    c.setDataFim(dto.getDataFim());
  }

  /** Regras do vínculo (como no registo de contrato). */
  private void garantirRegrasVinculo(ParamVinculoEntity vinculo, Set<String> tiposCarr, RelacaoLaboralReqDTO dto) {
    var flgSalario = vinculo != null ? vinculo.getFlgSalario() : null;
    if (tiposCarr.contains(ESCALAO) && !TipoSalarioVinculo.ehPccs(flgSalario))
      throw IgrpResponseStatusException.badRequest("O escalão só se aplica a vínculos com salário do PCCS.");
    if (tiposCarr.contains(CARGO) && (vinculo == null || !Integer.valueOf(1).equals(vinculo.getFlgContrato())))
      throw IgrpResponseStatusException.badRequest("O vínculo atual não tem cargo.");
    if (temCarreira(dto) && (vinculo == null || !Integer.valueOf(1).equals(vinculo.getFlgCarreira())))
      throw IgrpResponseStatusException.badRequest("O vínculo atual não tem carreira: indique Tem Carreira = Não.");
  }

  /** PCCS: o salário é o do escalão (se o escalão mudou). Fora do PCCS: o indicado. Sem salário: nenhum. */
  private BigDecimal salario(ParamVinculoEntity vinculo, Set<String> tiposCarr, ParamEscalaoEntity escalao,
                             RelacaoLaboralReqDTO dto) {
    var flgSalario = vinculo != null ? vinculo.getFlgSalario() : null;
    if (flgSalario == null || "NAO".equals(flgSalario)) return null;
    if (TipoSalarioVinculo.ehPccs(flgSalario))
      return tiposCarr.contains(ESCALAO) && escalao != null ? escalao.getValor() : null;
    if (dto.getSalario() != null && dto.getSalario().signum() < 0)
      throw IgrpResponseStatusException.badRequest("O salário não pode ser negativo.");
    return dto.getSalario();
  }

  // ===================================================================================== VENCIMENTO

  private void criarVencimento(TiposRelacionamentoEntity tiprel, FuncionarioEntity funcionario, BigDecimal valor,
                               RelacaoLaboralReqDTO dto, Estado estado) {
    var contrato = tiprel.getContrVinculoId();
    Long tmId = salarioTmIdDoContrato(contrato);
    if (tmId == null) return;
    var rem = new DefinicaoRemuneracaoEntity();
    rem.setValor(valor);
    rem.setEstado(estado);
    rem.setObs(REFERENTE);
    rem.setDataInicio(dto.getDataInicio());
    rem.setDataFim(dto.getDataFim());
    rem.setMoeda(moeda(dto));
    rem.setFunId(funcionario);
    rem.setUuid(UuidCreator.getTimeOrderedEpoch());
    rem.setTmId(entityManager.find(TipoMovimentoEntity.class, tmId));
    movimentoBloqueioRules.marcar(rem, vinculoId(contrato));
    definicaoRemuneracaoEntityRepository.save(rem);
    tipoRelRemPagHelper.associarLista(tiprel, List.of(rem), List.of());
  }

  /** Edição: altera o vencimento criado por este registo; se ainda não houver, cria-o. */
  private void editarVencimento(TiposRelacionamentoEntity rel, FuncionarioEntity funcionario, BigDecimal valor,
                                RelacaoLaboralReqDTO dto, Estado estadoNovas, LocalDate dataInicioAntiga) {
    Long tmId = salarioTmIdDoContrato(rel.getContrVinculoId());
    var proprio = funcionarioRules.getRemuneracoesAssociados(rel.getId()).stream()
        .filter(r -> tmId != null && r.getTmId() != null && Objects.equals(r.getTmId().getId(), tmId))
        .filter(r -> r.getEstado() == Estado.P
            || (r.getEstado() == Estado.A && REFERENTE.equals(r.getObs()) && Objects.equals(r.getDataInicio(), dataInicioAntiga)))
        .findFirst().orElse(null);
    if (proprio == null) {
      criarVencimento(rel, funcionario, valor, dto, estadoNovas);
      return;
    }
    proprio.setValor(valor);
    proprio.setMoeda(moeda(dto));
    proprio.setDataInicio(dto.getDataInicio());
    proprio.setDataFim(dto.getDataFim());
    definicaoRemuneracaoEntityRepository.save(proprio);
  }

  private Long salarioTmIdDoContrato(ContratoEntity contrato) {
    Long vinculoId = vinculoId(contrato);
    if (vinculoId == null) return null;
    var movREM = paramVinculoMovimentoEntityRepository
        .findByVinculoId_IdAndTipoAndEstado(vinculoId, "REM", Estado.A).stream().findFirst().orElse(null);
    return movREM != null && movREM.getTmId() != null ? movREM.getTmId().getId() : null;
  }

  private static Long vinculoId(ContratoEntity contrato) {
    return contrato != null && contrato.getVinculoId() != null ? contrato.getVinculoId().getId() : null;
  }

  // ===================================================================================== UTIL

  /** Tipos do multiselect (CSV), na ordem canónica; rejeita valores fora do domínio GESTAO_LABORAL. */
  static Set<String> tipos(String csv) {
    var recebidos = new HashSet<String>();
    if (csv != null)
      for (var t : csv.split(",")) {
        var v = ValidationUtil.trimToNull(t);
        if (v == null) continue;
        if (!TIPOS.contains(v))
          throw IgrpResponseStatusException.badRequest("Tipo de Relação Laboral inválido: " + v);
        recebidos.add(v);
      }
    var ordenados = new LinkedHashSet<String>();
    TIPOS.stream().filter(recebidos::contains).forEach(ordenados::add);
    return ordenados;
  }

  /** Tipos de um registo existente; registos antigos (sem estes tipos) só editam a situação laboral. */
  static Set<String> tiposDoRegisto(TiposRelacionamentoEntity rel) {
    var tipos = new LinkedHashSet<String>();
    if (rel.getTipoSituacao() != null) {
      var partes = List.of(rel.getTipoSituacao().split(","));
      TIPOS.stream().filter(t -> partes.stream().anyMatch(p -> t.equals(p.trim()))).forEach(tipos::add);
    }
    if (tipos.isEmpty()) tipos.add(SITUACAO_LABORAL);
    return tipos;
  }

  private static Set<String> filtrar(Set<String> tipos, Set<String> grupo) {
    var r = new LinkedHashSet<String>();
    tipos.stream().filter(grupo::contains).forEach(r::add);
    return r;
  }

  /** A linha foi criada por este registo (não é a mesma que o anterior já tinha). */
  private static boolean propria(Object atual, Object doAnterior) {
    if (atual == null) return false;
    if (doAnterior == null) return true;
    return !Objects.equals(idDe(atual), idDe(doAnterior));
  }

  private static Long idDe(Object o) {
    if (o instanceof SituacaoLaboralEntity s) return s.getId();
    if (o instanceof MobilidadeEntity m) return m.getId();
    if (o instanceof CarreiraEntity c) return c.getId();
    return null;
  }

  private void validarDatas(RelacaoLaboralReqDTO dto, TiposRelacionamentoEntity anterior) {
    if (dto.getDataInicio() == null)
      throw IgrpResponseStatusException.badRequest("Indique a Data Início.");
    if (dto.getDataFim() != null && dto.getDataFim().isBefore(dto.getDataInicio()))
      throw IgrpResponseStatusException.badRequest("A Data Fim não pode ser anterior à Data Início.");
    // Situação Atual = NÃO é um registo de histórico (decisão R7, 07/12): tem fim e não fecha nada, por isso
    // pode ser anterior à relação atual; as datas são responsabilidade do utilizador (R8).
    if (situacaoAtual(dto) == 0) {
      if (dto.getDataFim() == null)
        throw IgrpResponseStatusException.badRequest(
            "Com Situação Atual = Não o registo é histórico: indique a Data Fim.");
      return;
    }
    // O anterior fecha na véspera do novo: o novo tem de começar depois do início do anterior.
    if (anterior != null && anterior.getDataInicio() != null && !dto.getDataInicio().isAfter(anterior.getDataInicio()))
      throw IgrpResponseStatusException.badRequest("A Data Início tem de ser posterior a "
          + DateFormatter.localDateToString(anterior.getDataInicio()) + " (início da relação laboral anterior).");
  }

  private <T> T ref(Class<T> tipo, Long id, String mensagemSeVazio) {
    if (id == null) throw IgrpResponseStatusException.badRequest(mensagemSeVazio);
    var entity = entityManager.find(tipo, id);
    if (entity == null) throw IgrpResponseStatusException.badRequest(mensagemSeVazio);
    return entity;
  }

  private static RelacaoLaboralReqDTO obrigatorio(RelacaoLaboralReqDTO dto) {
    if (dto == null) throw IgrpResponseStatusException.badRequest("Dados da relação laboral em falta.");
    return dto;
  }

  private static int situacaoAtual(RelacaoLaboralReqDTO dto) {
    return Integer.valueOf(0).equals(dto.getSituacaoAtual()) ? 0 : 1;
  }

  private static boolean temCarreira(RelacaoLaboralReqDTO dto) {
    return Integer.valueOf(1).equals(dto.getTemCarreira());
  }

  private static String moeda(RelacaoLaboralReqDTO dto) {
    return StringUtils.hasText(dto.getMoeda()) ? dto.getMoeda().trim() : MOEDA_DEFAULT;
  }
}
