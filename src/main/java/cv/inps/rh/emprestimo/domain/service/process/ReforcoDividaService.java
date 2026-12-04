package cv.inps.rh.emprestimo.domain.service.process;

import cv.inps.rh.emprestimo.domain.service.EmprestimoNotificacaoService;
import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.emprestimo.application.constants.ParecerProcesso;
import cv.inps.rh.emprestimo.application.constants.ProcessStepAction;
import cv.inps.rh.emprestimo.application.dto.*;
import cv.inps.rh.emprestimo.domain.service.EmprestimoDocumentService;
import cv.inps.rh.emprestimo.domain.service.constants.*;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.config.ApplicationAuditorAware;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.EmprestimoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.PedidoDecisaoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.EmprestimoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.PedidoDecisaoEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.PedidoEntityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

@Transactional
@RequiredArgsConstructor
@Service
public class ReforcoDividaService {

  private final EmprestimoEntityRepository emprestimoEntityRepository;
  private final PedidoDecisaoEntityRepository pedidoDecisaoEntityRepository;
  private final PedidoEntityRepository pedidoEntityRepository;
  private final EmprestimoDocumentService documentService;
  private final EmprestimoNotificacaoService emprestimoNotificacaoService;
  private final EmprestimoHelper adiantamentoEmprestimoHelper;
  private final ApplicationAuditorAware auditorAware;

  public String saveUpdatePedidoReforco(PedidoReforcoRequestDTO obj) {

    var base = emprestimoEntityRepository.findByUuidOrThrow(obj.getEmprestimoId());
    var emEdicao = EmprestimoHelper.isSubprocessoEmCurso(base);
    if (emEdicao) {
      EmprestimoHelper.validarEtapaAtual(base, EtapaEmprestimo.PEDIDO);
    }
    var loan = emEdicao ? base.getEmprestimo() : base;

    var tipoSituacao = TipoSituacao.valueOf(obj.getTipoRenegociacao());

    var newLoan = emEdicao ? base : new EmprestimoEntity();
    if (!emEdicao) {
      newLoan.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
      adiantamentoEmprestimoHelper.iniciarSubprocesso(loan.getPedido());
    }
    newLoan.setValorReforco(obj.getValorReforco());
    newLoan.setTipoEmprestimo(TipoPedido.AQUISICAO_VIATURA.name());
    newLoan.setVersao(loan.getVersao() + 1);
    newLoan.setTipoSituacao(tipoSituacao.name());
    newLoan.setEmprestimo(loan);
    newLoan.setNrPrestacao(
        obj.getNumeroPrestacao() != null ? obj.getNumeroPrestacao() : loan.getNrPrestacao()
    );

    newLoan.setValorEmprestimo(loan.getValorEmprestimo());
    newLoan.setValorDivida(loan.getValorDivida());
    newLoan.setMotivo(obj.getMotivoReforco());
    newLoan.setEstado(StatusEmprestimo.POR_SUBMETER.name());
    newLoan.setPedido(loan.getPedido());
    newLoan.setJuro(loan.getJuro());
    newLoan.setTiprel(loan.getTiprel());
    newLoan.setMarca(loan.getMarca());
    newLoan.setAnoFabrico(loan.getAnoFabrico());
    newLoan.setTipoViatura(loan.getTipoViatura());
    newLoan.setCilincrada(loan.getCilincrada());
    newLoan.setCombustivel(loan.getCombustivel());
    newLoan.setEstadoViatura(loan.getEstadoViatura());
    newLoan.setNib(loan.getNib());
    newLoan.setBanco(loan.getBanco());
    newLoan.setNif(loan.getNif());
    newLoan.setSwift(loan.getSwift());
    newLoan.setValorPrestacao(loan.getValorPrestacao());
    newLoan.setRenogociacao(loan.getRenogociacao());
    newLoan.setTmId(loan.getTmId());
    newLoan.setTipoRenogociacao(loan.getTipoRenogociacao());
    newLoan.setFinalidade(loan.getFinalidade());
    newLoan.setMotivoFecho(loan.getMotivoFecho());
    newLoan.setValorJuroTotal(loan.getValorJuroTotal());
    newLoan.setDataInicio(EmprestimoHelper.dataInicioOriginal(loan));
    newLoan = emprestimoEntityRepository.save(newLoan);

    documentService.saveDocuments(
        obj.getDocumentos(),
        loan.getTiprel().getFunId(),
        newLoan.getUuid(),
        ReferenceName.RH_T_EMPRESTIMO + "_" + EtapaEmprestimo.PEDIDO.name()
    );

    if (obj.getAction().equals(ProcessStepAction.NEXT)) {

      newLoan.setEstado(StatusEmprestimo.SUBMETIDO.name());
      newLoan = emprestimoEntityRepository.save(newLoan);

      var order = newLoan.getPedido();
      order.setEtapa(EtapaEmprestimo.ANALISE_RH_REFORCO.name());
      pedidoEntityRepository.save(order);

      adiantamentoEmprestimoHelper.saveByTipoSituacao(
          tipoSituacao,
          newLoan,
          obj.getValorReforco(),
          obj.getNumeroPrestacao()
      );
    }

    return newLoan.getUuid();
  }

  public void saveUpdateDecisaoAnaliseRh(String uuid, AnaliseRhRequestDTO request) {

    var loan = emprestimoEntityRepository.findByUuidOrThrow(uuid);
    EmprestimoHelper.validarEtapaAtual(loan, EtapaEmprestimo.ANALISE_RH_REFORCO);
    loan.setNrPrestacao(request.getNumeroPrestacao());
    loan.setValorEmprestimo(request.getValorEmprestimo());
    loan.setJuro(request.getJuros());

    var order = loan.getPedido();
    order.setEtapa(EtapaEmprestimo.ANALISE_RH_REFORCO.name());

    if (request.getParecer() == ParecerProcesso.RETIFICACAO) {
      order.setEtapa(EtapaEmprestimo.PEDIDO.name());
      loan.setEstado(StatusEmprestimo.PENDENTE_COLABORADOR.name());
    } else if (request.getAction().equals(ProcessStepAction.NEXT)) {

      var responsavelParecer = Optional.ofNullable(request.getResponsavel())
          .map(AnaliseRhRequestDTO.Responsavel::parecer)
          .orElseThrow(() -> IgrpResponseStatusException.badRequest("O parecer do responsável é obrigatório"));

      switch (responsavelParecer) {
        case FAVORAVEL, DESFAVORAVEL -> {
          order.setEtapa(EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO.name());
          loan.setEstado(StatusEmprestimo.VALIDADO_RH.name());
        }
        case RETIFICACAO -> {
          order.setEtapa(EtapaEmprestimo.PEDIDO.name());
          loan.setEstado(StatusEmprestimo.PENDENTE_COLABORADOR.name());
        }
      }
    }

    pedidoEntityRepository.save(order);

    var decisionOP = pedidoDecisaoEntityRepository.findByPedidoAndEtapaAndEstado(
        order,
        EtapaEmprestimo.ANALISE_RH_REFORCO.name(),
        Estado.A.name()
    );
    decisionOP.ifPresent(
        obj -> {
          obj.setEstado(Estado.I.name());
          pedidoDecisaoEntityRepository.save(obj);
        });

    var newObj = new PedidoDecisaoEntity();
    newObj.setReferenciaId(loan.getId());
    newObj.setPedido(order);
    newObj.setDecisao(request.getParecer().name());
    newObj.setObs(request.getObservacao());
    newObj.setDataParecer(request.getData());
    Optional.ofNullable(request.getResponsavel())
        .ifPresent(resp -> {
          newObj.setParecerResponsavel(resp.parecer().name());
          newObj.setObservacaoResponsavel(resp.observacao());
          newObj.setUtilizadorObservacaoResponsavel(auditorAware.getCurrentSubjectName());
          newObj.setDataObservacaoResponsavel(LocalDateTime.now(ZoneId.systemDefault()));
          newObj.setDataParecerResponsavel(resp.data());
        });
    newObj.setEtapa(EtapaEmprestimo.ANALISE_RH_REFORCO.name());
    newObj.setReferencia(ProcessType.EMPRESTIMO.name());
    newObj.setEstado(Estado.A.name());
    newObj.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
    pedidoDecisaoEntityRepository.save(newObj);

    documentService.saveDocuments(
        request.getDocumentos(),
        loan.getTiprel().getFunId(),
        loan.getUuid(),
        ReferenceName.RH_T_EMPRESTIMO + "_" + EtapaEmprestimo.ANALISE_RH_REFORCO.name()
    );
  }


  public void saveUpdateDecisaoAnaliseFinanceira(String uuid, AnaliseFinanceiroRequestDTO request) {

    var loan = emprestimoEntityRepository.findByUuidOrThrow(uuid);
    EmprestimoHelper.validarEtapaAtual(loan, EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO);
    EmprestimoHelper.exigirObservacao(request.getParecer(), request.getObservacao());
    // Só o Reforço (valor novo a pagar) tem Cabimentação Orçamental; a alteração do nº de
    // prestações não gera cabimento.
    if (EmprestimoHelper.isRenegociacaoComPagamento(loan.getTipoSituacao())) {
      EmprestimoHelper.exigirCabimentacao(request.getCabimentacaoOrcamental());
      loan.setDescCabimentacaoOrcamental(request.getCabimentacaoOrcamental());
    } else {
      loan.setDescCabimentacaoOrcamental(null);
    }
    loan.setDescTaxaEsforco(request.getAvaliacaoTaxaEsforco());
    emprestimoEntityRepository.save(loan);

    var order = loan.getPedido();
    order.setEtapa(EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO.name());
    pedidoEntityRepository.save(order);

    // Retificar devolve já à etapa anterior (Gravar ou Seguinte), como na Análise RH; antes só
    // com Seguinte, e com Gravar o processo ficava parado na etapa com o parecer Retificação.
    if (request.getAction().equals(ProcessStepAction.NEXT) || request.getParecer() == ParecerProcesso.RETIFICACAO) {
      switch (request.getParecer()) {
        case FAVORAVEL -> {
          order.setEtapa(EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO.name());
          loan.setEstado(StatusEmprestimo.VALIDADO_DFI.name());
        }
        case DESFAVORAVEL -> {
          order.setEtapa(EtapaEmprestimo.ANALISE_RH_REFORCO.name());
          loan.setEstado(StatusEmprestimo.VALIDADO_DFI.name());
        }
        case RETIFICACAO -> {
          order.setEtapa(EtapaEmprestimo.ANALISE_RH_REFORCO.name());
          loan.setEstado(StatusEmprestimo.EM_CORRECAO.name());
        }
      }
    }

    pedidoEntityRepository.save(order);

    var decisionOP = pedidoDecisaoEntityRepository.findByPedidoAndEtapaAndEstado(
        order,
        EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO.name(),
        Estado.A.name()
    );
    decisionOP.ifPresent(
        obj -> {
          obj.setEstado(Estado.I.name());
          pedidoDecisaoEntityRepository.save(obj);
        });

    var newObj = new PedidoDecisaoEntity();
    newObj.setReferenciaId(loan.getId());
    newObj.setPedido(order);
    newObj.setDecisao(request.getParecer().name());
    newObj.setObs(request.getObservacao());
    newObj.setDataParecer(request.getData());
    newObj.setEtapa(EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO.name());
    newObj.setReferencia(ProcessType.EMPRESTIMO.name());
    newObj.setEstado(Estado.A.name());
    newObj.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
    newObj.setCreatedDate(request.getData().atStartOfDay());
    pedidoDecisaoEntityRepository.save(newObj);

    emprestimoEntityRepository.save(loan);
  }

  public void autorizarComissaoExecutiva(String uuid, AutorizacaoComissaoExecutivaDTO request) {

    var loan = emprestimoEntityRepository.findByUuidOrThrow(uuid);
    EmprestimoHelper.validarEtapaAtual(loan, EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO);

    var order = loan.getPedido();
    order.setEtapa(EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO.name());

    // Retificar devolve já à etapa anterior (Gravar ou Seguinte), como na Análise RH; antes só
    // com Seguinte, e com Gravar o processo ficava parado na etapa com o parecer Retificação.
    if (request.getAction().equals(ProcessStepAction.NEXT) || request.getParecer() == ParecerProcesso.RETIFICACAO) {
      switch (request.getParecer()) {
        // Toda a Renegociação (reforço ou nº de prestações) segue para o Contrato, como o Pedido
        // de Empréstimo (EM-020). É o Contrato que fecha: Cabimentado à espera do pagamento no
        // reforço, Ativo na alteração do nº de prestações.
        case FAVORAVEL -> {
          order.setEtapa(EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO.name());
          loan.setEstado(StatusEmprestimo.AUTORIZADO.name());
        }
        // Não Autorizado termina a Renegociação (antes voltava à Análise RH); o empréstimo
        // anterior volta a ficar em vigor (ver o fim do método).
        case DESFAVORAVEL -> loan.setEstado(StatusEmprestimo.NAO_AUTORIZADO.name());
        // A Comissão escolhe para onde volta: Pedido, Análise RH ou Análise Financeira.
        case RETIFICACAO -> order.setEtapa(EmprestimoHelper.retificarAutorizacao(
            loan, request.getEtapaRetificacao(),
            EtapaEmprestimo.ANALISE_RH_REFORCO, EtapaEmprestimo.ANALISE_FINANCEIRA_REFORCO).name());
      }
    }

    pedidoEntityRepository.save(order);

    var decisionOP = pedidoDecisaoEntityRepository.findByPedidoAndEtapaAndEstado(
        order,
        EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO.name(),
        Estado.A.name()
    );
    decisionOP.ifPresent(
        obj -> {
          obj.setEstado(Estado.I.name());
          pedidoDecisaoEntityRepository.save(obj);
        });

    var newObj = new PedidoDecisaoEntity();
    newObj.setReferenciaId(loan.getId());
    newObj.setPedido(order);
    newObj.setDecisao(request.getParecer().name());
    newObj.setObs(request.getObservacao());
    newObj.setDataParecer(request.getData());
    newObj.setEtapa(EtapaEmprestimo.AUTORIZAR_COMISSAO_EXECUTIVA_REFORCO.name());
    newObj.setReferencia(ProcessType.EMPRESTIMO.name());
    newObj.setEstado(Estado.A.name());
    newObj.setUuid(UuidCreator.getTimeOrderedEpoch().toString());
    newObj.setCreatedDate(request.getData().atStartOfDay());
    pedidoDecisaoEntityRepository.save(newObj);

    // Decisão da Comissão Executiva: notifica quem fez a Validação Responsável na Análise RH.
    if (request.getAction().equals(ProcessStepAction.NEXT) || request.getParecer() == ParecerProcesso.RETIFICACAO) {
      emprestimoNotificacaoService.notificarDecisaoAutorizacao(
          loan, EtapaEmprestimo.ANALISE_RH_REFORCO, request.getParecer(), request.getObservacao());
    }

    if (StatusEmprestimo.NAO_AUTORIZADO.name().equals(loan.getEstado()) && loan.getEmprestimo() != null) {
      emprestimoEntityRepository.save(loan);
      adiantamentoEmprestimoHelper.reporEmprestimoAnterior(loan);
    }
  }

  public void elaborarContrato(String uuid, ElaboracaoContratoRequestDTO request) {

    var isNext = request.getAction().equals(ProcessStepAction.NEXT);

    var loan = emprestimoEntityRepository.findByUuidOrThrow(uuid);
    EmprestimoHelper.validarEtapaAtual(loan, EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO);

    // A data de início mantém-se a do empréstimo inicial (a renegociação não abre novo prazo).
    loan.setDataInicio(EmprestimoHelper.dataInicioOriginal(loan));

    if (isNext) {
      var comPagamento = EmprestimoHelper.isRenegociacaoComPagamento(loan.getTipoSituacao());
      loan.setEstado(comPagamento ? StatusEmprestimo.CABIMENTADO.name() : StatusEmprestimo.ATIVO.name());
    }
    emprestimoEntityRepository.save(loan);

    var step = isNext ?
        EtapaEmprestimo.PAGAMENTO :
        EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO;

    var order = loan.getPedido();
    order.setEtapa(step.name());
    pedidoEntityRepository.save(order);

    documentService.saveDocuments(
        request.getDocumentos(),
        loan.getTiprel().getFunId(),
        loan.getUuid(),
        ReferenceName.RH_T_EMPRESTIMO + "_" + EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO.name()
    );
    adiantamentoEmprestimoHelper.registarExecucaoEtapa(loan, EtapaEmprestimo.ELABORAR_CONTRATO_REFORCO);
  }
}
