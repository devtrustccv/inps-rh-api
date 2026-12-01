package cv.inps.rh.emprestimo.domain.service.process;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.emprestimo.application.dto.PlanoFinanceiroRowDTO;
import cv.inps.rh.emprestimo.domain.service.FinancialPlanHelper;
import cv.inps.rh.emprestimo.domain.service.constants.EtapaEmprestimo;
import cv.inps.rh.emprestimo.domain.service.constants.ProcessType;
import cv.inps.rh.emprestimo.domain.service.constants.StatusEmprestimo;
import cv.inps.rh.emprestimo.domain.service.constants.TipoSituacao;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.EmprestimoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.PedidoDecisaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.PedidoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.PlanoFinanceiroEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.ParamEmprestimoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.EmprestimoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.PedidoDecisaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.PedidoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.PlanoFinanceiroEntityRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Transactional
@RequiredArgsConstructor
@Service
public class EmprestimoHelper {

  private static final Logger LOGGER = LoggerFactory.getLogger(EmprestimoHelper.class);

  private final EmprestimoEntityRepository emprestimoEntityRepository;
  private final PlanoFinanceiroEntityRepository planoFinanceiroEntityRepository;
  private final PedidoDecisaoEntityRepository pedidoDecisaoEntityRepository;
  private final PedidoEntityRepository pedidoEntityRepository;
  private final ParamEmprestimoEntityRepository paramEmprestimoEntityRepository;

  /** Máximo de prestações quando a carreira do colaborador não tem parametrização. */
  public static final long NUMERO_LIMITE_PRESTACOES = 72L;

  /**
   * Limites do pedido (especificação 3.2.3.1): valor ≤ limite da carreira do colaborador e nº de
   * prestações ≤ limite parametrizado (72 por omissão) — RH_T_PARAM_EMPRESTIMO. Antes não havia
   * validação e aceitava, por exemplo, 999 999 999 CVE em 100 prestações.
   */
  public void validarLimitesEmprestimo(TiposRelacionamentoEntity tiprel, java.math.BigDecimal valor, Long nrPrestacoes) {
    var carrPccs = tiprel != null && tiprel.getCarreiraId() != null ? tiprel.getCarreiraId().getCarrPccsId() : null;
    var param = carrPccs == null ? java.util.Optional.<cv.inps.rh.shared.infrastructure.persistence.entity.ParamEmprestimoEntity>empty()
        : paramEmprestimoEntityRepository.findFirstByCarrPccs_IdAndEstadoOrderByIdDesc(carrPccs.getId(), Estado.A.name());

    var valorLimite = param.map(cv.inps.rh.shared.infrastructure.persistence.entity.ParamEmprestimoEntity::getValorLimite).orElse(null);
    if (valor != null && valorLimite != null && valor.compareTo(valorLimite) > 0) {
      throw IgrpResponseStatusException.badRequest(String.format(
          "Valor Empréstimo ultrapassou o limite do valor do empréstimo (limite: %s CVE).",
          valorLimite.stripTrailingZeros().toPlainString()));
    }
    var numeroLimite = param.map(cv.inps.rh.shared.infrastructure.persistence.entity.ParamEmprestimoEntity::getNumeroLimite)
        .orElse(NUMERO_LIMITE_PRESTACOES);
    if (nrPrestacoes != null && nrPrestacoes > numeroLimite) {
      throw IgrpResponseStatusException.badRequest(String.format(
          "Número de prestações ultrapassou o limite estipulado (máximo: %d).", numeroLimite));
    }
  }

  private static final List<String> ETAPAS_SUBPROCESSO = List.of(
      EtapaEmprestimo.ANALISE_RH_ADIANTAMENTO.name(),
      EtapaEmprestimo.VERIFICACAO_ADIANTAMENTO.name(),
      EtapaEmprestimo.ANALISE_RH_REFORCO.name(),
      EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO.name(),
      EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO.name(),
      EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO.name(),
      // o pagamento confirmado é por versão: a confirmação do subprocesso não reescreve a do anterior
      EtapaEmprestimo.PAGAMENTO.name()
  );

  /** Decisão das etapas sem parecer (ex.: Elaboração de Contrato): só regista quem executou e quando. */
  public static final String DECISAO_EXECUTADO = "EXECUTADO";

  /**
   * Regista a execução de uma etapa sem parecer em RH_T_PEDIDO_DECISAO, para o ecrã mostrar
   * "Executado Por" / "Data Execução" como nas restantes etapas (antes não havia registo).
   */
  public void registarExecucaoEtapa(EmprestimoEntity loan, EtapaEmprestimo etapa) {
    registarExecucaoEtapa(loan, etapa, DECISAO_EXECUTADO, LocalDate.now(ZoneId.systemDefault()), null);
  }

  /**
   * Execução de uma etapa sem parecer (Contrato, Pagamento), por versão do empréstimo: o pedido é
   * partilhado pelas versões e antes havia um só registo por etapa — o pagamento de um Reforço
   * reescrevia o da Viatura. O registo ativo de outra versão é arquivado e a versão ganha o seu.
   */
  public void registarExecucaoEtapa(EmprestimoEntity loan, EtapaEmprestimo etapa, String decisaoValor,
                                    LocalDate data, String observacao) {
    var pedido = loan.getPedido();
    var atual = pedidoDecisaoEntityRepository
        .findByPedidoAndEtapaAndEstado(pedido, etapa.name(), Estado.A.name());
    var daVersao = atual.filter(d -> d.getReferenciaId() == null || d.getReferenciaId().equals(loan.getId()));
    if (atual.isPresent() && daVersao.isEmpty()) {
      atual.get().setEstado(Estado.I.name());
      pedidoDecisaoEntityRepository.save(atual.get());
    }
    var decisao = daVersao
        .orElseGet(() -> {
          var nova = new PedidoDecisaoEntity();
          nova.setPedido(pedido);
          nova.setDecisao(decisaoValor);
          nova.setEtapa(etapa.name());
          nova.setReferencia(ProcessType.EMPRESTIMO.name());
          nova.setEstado(Estado.A.name());
          nova.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
          return nova;
        });
    decisao.setReferenciaId(loan.getId());
    decisao.setDecisao(decisaoValor);
    decisao.setDataParecer(data);
    if (observacao != null) {
      decisao.setObs(observacao);
    }
    pedidoDecisaoEntityRepository.save(decisao);
  }

  /**
   * Gravar/Seguinte só na etapa em que o processo se encontra. Antes cada endpoint repunha a etapa
   * do pedido na sua — consultar uma etapa anterior e gravar fazia o processo recuar. Processos
   * encerrados (concluídos, cancelados, desistidos) já não aceitam alterações nas etapas.
   */
  public static void validarEtapaAtual(EmprestimoEntity loan, EtapaEmprestimo etapa) {
    var estado = loan.getEstado();
    var encerrado = java.util.Map.of(
        StatusEmprestimo.CANCELADO.name(), "cancelado",
        StatusEmprestimo.DESISTENCIA.name(), "encerrado por desistência",
        StatusEmprestimo.NAO_AUTORIZADO.name(), "encerrado (não autorizado pela Comissão Executiva)",
        StatusEmprestimo.ATIVO.name(), "concluído");
    if (estado != null && encerrado.containsKey(estado)) {
      throw IgrpResponseStatusException.badRequest(
          "O processo está " + encerrado.get(estado) + " e já não pode ser alterado.");
    }
    var atual = loan.getPedido() != null ? loan.getPedido().getEtapa() : null;
    if (etapa.name().equals(atual)) {
      return;
    }
    // Subprocessos submetidos antes da correção do Seguinte do pedido ficaram com a etapa PEDIDO:
    // na prática estão na Análise RH.
    var analiseRh = etapa == EtapaEmprestimo.ANALISE_RH_PEDIDO
        || etapa == EtapaEmprestimo.ANALISE_RH_ADIANTAMENTO
        || etapa == EtapaEmprestimo.ANALISE_RH_REFORCO;
    if (analiseRh && EtapaEmprestimo.PEDIDO.name().equals(atual)
        && StatusEmprestimo.SUBMETIDO.name().equals(estado)) {
      return;
    }
    var descricao = atual == null ? "-" : java.util.Arrays.stream(EtapaEmprestimo.values())
        .filter(e -> e.name().equals(atual))
        .map(EtapaEmprestimo::getDescription)
        .findFirst()
        .orElse(atual);
    throw IgrpResponseStatusException.badRequest(
        "A etapa «" + etapa.getDescription() + "» não está em curso: o processo encontra-se em «"
            + descricao + "». Pode consultá-la, mas não gravar.");
  }

  /**
   * true se {@code base} é um subprocesso ainda em curso (a editar no próprio registo); false se é
   * o empréstimo em vigor (inicial, ou subprocesso já concluído — ATIVO/CABIMENTADO), a partir do
   * qual se cria uma versão nova. Um subprocesso cancelado/desistido não pode ser reaberto.
   */
  /** Subprocesso terminado sem ficar em vigor: cancelado, desistência ou não autorizado. */
  /**
   * Retificação na Autorização Comissão Executiva: a Comissão escolhe a etapa para onde o processo
   * volta (Pedido, Análise RH ou Análise Financeira; por omissão a Análise Financeira). Devolve a
   * etapa e acerta o estado: Pendente Colaborador no Pedido (EM-005), Em Correção nas análises.
   */
  public static EtapaEmprestimo retificarAutorizacao(EmprestimoEntity loan, String escolhida,
      EtapaEmprestimo analiseRh, EtapaEmprestimo analiseFinanceira) {
    var permitidas = java.util.List.of(EtapaEmprestimo.PEDIDO, analiseRh, analiseFinanceira);
    var etapa = analiseFinanceira;
    if (org.springframework.util.StringUtils.hasText(escolhida)) {
      etapa = permitidas.stream()
          .filter(e -> e.name().equals(escolhida))
          .findFirst()
          .orElseThrow(() -> IgrpResponseStatusException.badRequest(
              "Etapa de retificação inválida: escolha Pedido, Análise RH ou Análise Financeira."));
    }
    loan.setEstado(etapa == EtapaEmprestimo.PEDIDO
        ? StatusEmprestimo.PENDENTE_COLABORADOR.name()
        : StatusEmprestimo.EM_CORRECAO.name());
    return etapa;
  }

  /** Cabimentação Orçamental da Análise Financeira — só quando há valor a pagar (Viatura, Reforço). */
  public static void exigirCabimentacao(String cabimentacaoOrcamental) {
    if (!org.springframework.util.StringUtils.hasText(cabimentacaoOrcamental)) {
      throw IgrpResponseStatusException.badRequest("A Cabimentação Orçamental é obrigatória.");
    }
  }

  /** Renegociação com valor a pagar: só estas têm Cabimentação e Cabimento/Pagamento. */
  public static boolean isRenegociacaoComPagamento(String tipoSituacao) {
    return TipoSituacao.REFORCO_CAPITAL.name().equals(tipoSituacao)
        || TipoSituacao.REFORCO_AUMENTO_VALOR.name().equals(tipoSituacao)
        || TipoSituacao.REFORCO_AUMENTO_VALOR_AUMENTO_PRESTACAO.name().equals(tipoSituacao);
  }

  /**
   * Data de início do empréstimo inicial: as versões (Amortização/Renegociação) mantêm-na. Versões
   * antigas não a copiavam — sobe pela cadeia até encontrar uma.
   */
  public static LocalDate dataInicioOriginal(EmprestimoEntity loan) {
    var atual = loan;
    for (int i = 0; atual != null && i < 50; i++) {
      if (atual.getDataInicio() != null) {
        return atual.getDataInicio();
      }
      atual = atual.getEmprestimo();
    }
    return null;
  }

  /**
   * EM-011 (melhoria 11/08): Não Conforme e Retificação exigem observação — é o que a etapa
   * anterior mostra como motivo.
   */
  public static void exigirObservacao(cv.inps.rh.emprestimo.application.constants.ParecerProcesso parecer, String observacao) {
    if ((parecer == cv.inps.rh.emprestimo.application.constants.ParecerProcesso.DESFAVORAVEL
        || parecer == cv.inps.rh.emprestimo.application.constants.ParecerProcesso.RETIFICACAO)
        && !org.springframework.util.StringUtils.hasText(observacao)) {
      throw IgrpResponseStatusException.badRequest("A observação é obrigatória quando o parecer é Não Conforme ou Retificação.");
    }
  }

  public static boolean isSubprocessoTerminado(String estado) {
    return StatusEmprestimo.CANCELADO.name().equals(estado)
        || StatusEmprestimo.DESISTENCIA.name().equals(estado)
        || StatusEmprestimo.NAO_AUTORIZADO.name().equals(estado);
  }

  /**
   * Subprocesso (Amortização/Renegociação) terminado sem ficar em vigor: o empréstimo anterior volta
   * a ser o que está em vigor — plano reativado e o pedido (partilhado por todas as versões) volta a
   * PAGAMENTO, a etapa final de um empréstimo concluído.
   */
  public void reporEmprestimoAnterior(EmprestimoEntity subprocesso) {

    var anterior = subprocesso.getEmprestimo();
    planoFinanceiroEntityRepository.inativarPlanos(subprocesso.getId());
    if (planoFinanceiroEntityRepository.countByEmprestimo_IdAndEstado(anterior.getId(), Estado.A.name()) == 0) {
      planoFinanceiroEntityRepository.reativarPlanos(anterior.getId());
    }

    var pedido = subprocesso.getPedido();
    pedido.setEtapa(EtapaEmprestimo.PAGAMENTO.name());
    pedidoEntityRepository.save(pedido);
  }

  public static boolean isSubprocessoEmCurso(EmprestimoEntity base) {
    var estado = base.getEstado();
    // Empréstimo em vigor = Ativo (pago e em reembolso): é a partir dele que nasce uma versão nova.
    if (base.getEmprestimo() == null || StatusEmprestimo.ATIVO.name().equals(estado)) {
      if (!StatusEmprestimo.ATIVO.name().equals(estado)) {
        throw IgrpResponseStatusException.badRequest(
            "Só é possível iniciar uma Amortização ou Renegociação num empréstimo Ativo (já pago).");
      }
      return false;
    }
    if (isSubprocessoTerminado(estado)) {
      throw IgrpResponseStatusException.badRequest(
          "Este subprocesso foi cancelado ou não autorizado. Inicie um novo a partir do empréstimo em vigor.");
    }
    // subprocesso ainda não concluído (inclui Cabimentado à espera do pagamento): edita-se no próprio registo
    return true;
  }


  /**
   * Novo subprocesso (Amortização/Renegociação) sobre um empréstimo em vigor. Todas as versões
   * partilham o mesmo pedido e as decisões ficam ligadas ao pedido, por isso um 2.º subprocesso
   * herdava a etapa e os pareceres do 1.º (abria já na Verificação, com o parecer anterior
   * preenchido, e gravar reescrevia essa decisão). Arquiva as decisões activas das etapas de
   * subprocesso e põe o pedido na etapa inicial.
   */
  public void iniciarSubprocesso(PedidoEntity pedido) {
    var ativas = pedidoDecisaoEntityRepository.findByPedidoAndEtapaInAndEstado(
        pedido, ETAPAS_SUBPROCESSO, Estado.A.name());
    ativas.forEach(decisao -> decisao.setEstado(Estado.I.name()));
    pedidoDecisaoEntityRepository.saveAll(ativas);
    pedido.setEtapa(EtapaEmprestimo.PEDIDO.name());
    pedidoEntityRepository.save(pedido);
  }

  public void saveByTipoSituacao(TipoSituacao tipoSituacao, EmprestimoEntity newLoan, BigDecimal value, Long newNumeroPrestacao) {

    var initialLoan = newLoan.getEmprestimo();

    // NEXT repetido (pedido reaberto após Retificação): o plano desta versão é regenerado, não
    // acrescentado ao que já tinha.
    planoFinanceiroEntityRepository.apagarPlanos(newLoan.getId());

    LOGGER.debug("TIPO SITUACAO: {}, LOAN ID: {}, VALUE: {}, NUMERO PRESTACOES: {}", tipoSituacao, newLoan.getId(), value, newNumeroPrestacao);

    var allInitialPlans = planoFinanceiroEntityRepository.findAllByEmprestimo(initialLoan);
    var allInitialPaidPlans = allInitialPlans.stream()
        .filter(obj -> FinancialPlanHelper.FLG_PAGO.equals(obj.getFlgPago()))
        .toList();
    var numberOfPaidPlans = allInitialPaidPlans.size();
    var firstNewPlanNumber = numberOfPaidPlans + 1L;

    copyPaidPlans(allInitialPaidPlans, newLoan);

    planoFinanceiroEntityRepository.inativarPlanos(initialLoan.getId());

    // adiantamento valor, valor em divida diminui , valor pago , valor adiantado
    // adiantamento na prestacao, diminuir numero de prestacao e valor prestacao
    // reforço mexe com valor em divida e com valor reforço
    // reforço sobre prestacao mexe com valor prestacao e com numero de prestacao

    // A versão mantém a data de início do empréstimo inicial: as prestações novas continuam o
    // calendário a seguir às já pagas (sem data, começam no mês seguinte a hoje).
    var startDate = newLoan.getDataInicio() != null
        ? newLoan.getDataInicio().plusMonths(numberOfPaidPlans)
        : LocalDate.now(ZoneId.systemDefault());

    List<PlanoFinanceiroRowDTO> newPlans = new ArrayList<>();

    switch (tipoSituacao) {
      // Renegociação: saldo e nº de prestações do plano novo vêm do planoRenegociacao — o mesmo
      // cálculo que a simulação do Pedido mostra antes de submeter.
      case REFORCO_AUMENTO_VALOR, REFORCO_CAPITAL, REFORCO_AUMENTO_PRESTACAO,
          ADIANTAMENTO_DIMINUICAO_PRESTACAO, AUMENTO_PRESTACAO, REDUCAO_PRESTACAO,
          REFORCO_AUMENTO_VALOR_AUMENTO_PRESTACAO -> {
        var novo = planoRenegociacao(tipoSituacao, newLoan.getValorDivida(), newLoan.getNrPrestacao(),
            numberOfPaidPlans, value, newNumeroPrestacao);
        if (novo == null) {
          throw IgrpResponseStatusException.badRequest(
              "Indique o valor do reforço ou o nº de prestações da renegociação.");
        }
        if (comReforco(tipoSituacao)) {
          newLoan.setValorReforco(value);
        }
        if (porPrestacoes(tipoSituacao)) {
          newLoan.setNrPrestacao(newNumeroPrestacao);
        }
        newLoan.setValorDivida(novo.saldo());
        emprestimoEntityRepository.save(newLoan);

        newPlans = FinancialPlanHelper.generateFinancialPlan(
            novo.saldo(),
            newLoan.getJuro().divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP),
            novo.numeroPrestacoes(),
            startDate,
            firstNewPlanNumber
        );
      }
      case ADIANTAMENTO_PAGAMENTO_ANTECIPADO -> {

        var numeroPrestacoes = (newLoan.getNrPrestacao() - numberOfPaidPlans);

        newLoan.setValorAdiantado(value);
        newLoan.setValorDivida(newLoan.getValorDivida().subtract(value));
        emprestimoEntityRepository.save(newLoan);

        newPlans = FinancialPlanHelper.generateFinancialPlan(
            newLoan.getValorDivida(),
            newLoan.getJuro().divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP),
            (int) numeroPrestacoes,
            startDate,
            firstNewPlanNumber
        );
      }
      case ADIANTAMENTO_PAGAMENTO_ANTECIPADO_DIMINUICAO_PRESTACAO -> {

        newLoan.setValorAdiantado(value);
        newLoan.setNrPrestacao(newNumeroPrestacao);
        newLoan.setValorDivida(newLoan.getValorDivida().subtract(value));
        emprestimoEntityRepository.save(newLoan);

        newPlans = FinancialPlanHelper.generateFinancialPlan(
            newLoan.getValorDivida(),
            newLoan.getJuro().divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP),
            newNumeroPrestacao.intValue(),
            startDate,
            firstNewPlanNumber
        );
      }
      // Amortização: parte do saldo em dívida (principal das prestações por pagar), não do valor
      // inicial do empréstimo.
      case AMORTIZACAO_PARCIAL -> {
        var porPagar = prestacoesPorPagar(allInitialPlans);
        var saldo = saldoEmDivida(porPagar);
        if (value == null || value.signum() <= 0 || value.compareTo(saldo) >= 0) {
          throw IgrpResponseStatusException.badRequest(String.format(
              "Na Amortização Parcial o valor tem de ser superior a 0 e inferior ao saldo em dívida (%s). "
                  + "Para liquidar a dívida escolha Amortização Total.", saldo.setScale(0, RoundingMode.HALF_UP).toPlainString()));
        }

        newLoan.setValorAdiantado(value);
        newLoan.setValorDivida(saldo.subtract(value));
        newLoan.setNrPrestacao((long) numberOfPaidPlans + porPagar.size());
        emprestimoEntityRepository.save(newLoan);

        // mantém o nº de prestações em falta; desce o valor da prestação
        newPlans = FinancialPlanHelper.generateFinancialPlan(
            newLoan.getValorDivida(),
            newLoan.getJuro().divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP),
            porPagar.size(),
            startDate,
            firstNewPlanNumber
        );
      }
      case AMORTIZACAO_TOTAL -> {
        // liquida o saldo em dívida: ficam só as prestações já pagas
        newLoan.setValorAdiantado(saldoEmDivida(prestacoesPorPagar(allInitialPlans)));
        newLoan.setValorDivida(BigDecimal.ZERO);
        newLoan.setNrPrestacao((long) numberOfPaidPlans);
        newLoan.setValorPrestacao(BigDecimal.ZERO);
        emprestimoEntityRepository.save(newLoan);
      }
    }

    savePlans(newLoan, newPlans);

    // A versão nova herdava a prestação/juros do empréstimo anterior; passam a ser os do plano
    // agora gerado (lista, resumo e Pagamento mostram estes valores).
    if (newPlans != null && !newPlans.isEmpty()) {
      newLoan.setValorPrestacao(newPlans.getFirst().pagamento());
      newLoan.setValorJuroTotal(newPlans.stream()
          .map(PlanoFinanceiroRowDTO::juros)
          .filter(java.util.Objects::nonNull)
          .reduce(BigDecimal.ZERO, BigDecimal::add));
      emprestimoEntityRepository.save(newLoan);
    }
  }

  /** Saldo em dívida e nº de prestações do plano novo de uma Renegociação. */
  public record PlanoRenegociacao(BigDecimal saldo, int numeroPrestacoes) {}

  private static boolean comReforco(TipoSituacao tipo) {
    return tipo == TipoSituacao.REFORCO_CAPITAL || tipo == TipoSituacao.REFORCO_AUMENTO_VALOR
        || tipo == TipoSituacao.REFORCO_AUMENTO_VALOR_AUMENTO_PRESTACAO;
  }

  private static boolean porPrestacoes(TipoSituacao tipo) {
    return tipo != TipoSituacao.REFORCO_CAPITAL && tipo != TipoSituacao.REFORCO_AUMENTO_VALOR;
  }

  /**
   * Plano novo de uma Renegociação a partir do empréstimo em vigor: o Reforço soma o valor ao saldo
   * e mantém as prestações em falta; o aumento/redução do nº de prestações reparte o mesmo saldo
   * pelo novo prazo. null quando falta o valor ou o nº de prestações do tipo escolhido.
   */
  static PlanoRenegociacao planoRenegociacao(TipoSituacao tipo, BigDecimal valorDivida, Long nrPrestacao,
      long pagas, BigDecimal valor, Long novoNumeroPrestacoes) {
    if (valorDivida == null) return null;
    return switch (tipo) {
      case REFORCO_AUMENTO_VALOR, REFORCO_CAPITAL -> valor == null || nrPrestacao == null ? null
          : new PlanoRenegociacao(valorDivida.add(valor), (int) (nrPrestacao - pagas));
      case REFORCO_AUMENTO_PRESTACAO, ADIANTAMENTO_DIMINUICAO_PRESTACAO, AUMENTO_PRESTACAO, REDUCAO_PRESTACAO ->
          novoNumeroPrestacoes == null ? null
              : new PlanoRenegociacao(valorDivida, novoNumeroPrestacoes.intValue());
      case REFORCO_AUMENTO_VALOR_AUMENTO_PRESTACAO -> valor == null || novoNumeroPrestacoes == null ? null
          : new PlanoRenegociacao(valorDivida.subtract(valor), novoNumeroPrestacoes.intValue());
      default -> null;
    };
  }

  /**
   * Plano que o Seguinte do Pedido de Renegociação vai gravar, sem gravar nada (o Pedido mostra-o
   * enquanto se preenche): as prestações já pagas do empréstimo em vigor e as novas, com as mesmas
   * contas do {@link #saveByTipoSituacao}.
   */
  public List<PlanoFinanceiroRowDTO> simularRenegociacao(EmprestimoEntity emVigor, TipoSituacao tipo,
      BigDecimal valor, Long novoNumeroPrestacoes) {
    var pagas = planoFinanceiroEntityRepository.findAllByEmprestimo(emVigor).stream()
        .filter(p -> FinancialPlanHelper.FLG_PAGO.equals(p.getFlgPago()))
        .sorted(java.util.Comparator.comparing(PlanoFinanceiroEntity::getNrOrdemPrestacao))
        .toList();
    // No Pedido o nº de prestações da versão é o pedido (se indicado), senão o do empréstimo em vigor.
    var nrPrestacao = novoNumeroPrestacoes != null ? novoNumeroPrestacoes : emVigor.getNrPrestacao();
    var novo = planoRenegociacao(tipo, emVigor.getValorDivida(), nrPrestacao, pagas.size(), valor,
        novoNumeroPrestacoes);
    if (novo == null || novo.numeroPrestacoes() <= 0 || emVigor.getJuro() == null) {
      return List.of();
    }
    var dataInicio = dataInicioOriginal(emVigor);
    var linhas = new ArrayList<PlanoFinanceiroRowDTO>();
    pagas.forEach(p -> linhas.add(new PlanoFinanceiroRowDTO(
        p.getNrOrdemPrestacao(), p.getEstado(), p.getFlgPago(), p.getDataPagamento(), p.getSaldoInicial(),
        p.getValorPago() != null ? p.getValorPago()
            : java.util.Objects.requireNonNullElse(p.getValorPrincipal(), BigDecimal.ZERO)
                .add(java.util.Objects.requireNonNullElse(p.getValorJuros(), BigDecimal.ZERO)),
        p.getValorPrincipal(), p.getValorJuros(), p.getSaldoFinal())));
    // Prestação = principal + juros, como o plano gravado mostra no "Ver Plano" (getPlanoFinanceiro).
    FinancialPlanHelper.generateFinancialPlan(
            novo.saldo(),
            emVigor.getJuro().divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP),
            novo.numeroPrestacoes(),
            dataInicio != null ? dataInicio.plusMonths(pagas.size()) : LocalDate.now(ZoneId.systemDefault()),
            pagas.size() + 1L)
        .forEach(r -> linhas.add(new PlanoFinanceiroRowDTO(
            r.numero(), r.estado(), r.flagPago(), r.dataPagamento(), r.saldoInicial(),
            java.util.Objects.requireNonNullElse(r.principal(), BigDecimal.ZERO)
                .add(java.util.Objects.requireNonNullElse(r.juros(), BigDecimal.ZERO)),
            r.principal(), r.juros(), r.saldoFinal())));
    return linhas;
  }

  // Sem filtrar o estado: o plano do empréstimo anterior fica inativo logo no 1.º Seguinte do
  // pedido, e o pedido reenviado (após Retificação) ficava com saldo 0.
  private static List<PlanoFinanceiroEntity> prestacoesPorPagar(List<PlanoFinanceiroEntity> planos) {
    return planos.stream()
        .filter(p -> !FinancialPlanHelper.FLG_PAGO.equals(p.getFlgPago()))
        .toList();
  }

  private static BigDecimal saldoEmDivida(List<PlanoFinanceiroEntity> porPagar) {
    return porPagar.stream()
        .map(PlanoFinanceiroEntity::getValorPrincipal)
        .filter(java.util.Objects::nonNull)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  // Fundo Social / Recuperação geram o plano já na submissão do pedido, mas
  // só o ativam depois da Validação Empréstimo — daí o estado ser
  // parametrizável em vez de sempre 'A' (Ativo).
  public void savePlans(EmprestimoEntity entity, List<PlanoFinanceiroRowDTO> plan) {
    var plans = plan.stream()
        .map(obj -> {
          var newPlan = new PlanoFinanceiroEntity();
          newPlan.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
          newPlan.setEstado(obj.estado());
          newPlan.setFlgPago(obj.flagPago());
          // Prestação já paga (ex.: "Total Prestações Pagas" no registo): valor pago = prestação.
          if (FinancialPlanHelper.FLG_PAGO.equals(obj.flagPago())) {
            newPlan.setValorPago(obj.pagamento());
          }
          newPlan.setEmprestimo(entity);
          newPlan.setDataPagamento(obj.dataPagamento());
          newPlan.setNrOrdemPrestacao(obj.numero());
          newPlan.setValorPrincipal(obj.principal());
          newPlan.setValorJuros(obj.juros());
          newPlan.setSaldoInicial(obj.saldoInicial());
          newPlan.setSaldoFinal(obj.saldoFinal());
          return newPlan;
        })
        .toList();
    planoFinanceiroEntityRepository.saveAll(plans);
  }

  private void copyPaidPlans(List<PlanoFinanceiroEntity> allInitialPaidPlans, EmprestimoEntity newLoan) {
    var paidPlans = allInitialPaidPlans.stream()
        .map(obj -> {
          var copiedPlan = new PlanoFinanceiroEntity();
          copiedPlan.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
          copiedPlan.setEstado(Estado.A.name());
          copiedPlan.setEmprestimo(newLoan);
          copiedPlan.setNrOrdemPrestacao(obj.getNrOrdemPrestacao());
          copiedPlan.setDataPagamento(obj.getDataPagamento());
          copiedPlan.setValorPrincipal(obj.getValorPrincipal());
          copiedPlan.setValorJuros(obj.getValorJuros());
          copiedPlan.setFlgPago(obj.getFlgPago());
          copiedPlan.setValorPago(obj.getValorPago());
          copiedPlan.setDefpId(obj.getDefpId());
          copiedPlan.setSaldoInicial(obj.getSaldoInicial());
          copiedPlan.setSaldoFinal(obj.getSaldoFinal());
          return copiedPlan;
        })
        .toList();

    planoFinanceiroEntityRepository.saveAll(paidPlans);
  }
}
