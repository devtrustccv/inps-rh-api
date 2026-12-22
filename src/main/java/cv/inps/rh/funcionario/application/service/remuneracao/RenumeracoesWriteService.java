package cv.inps.rh.funcionario.application.service.remuneracao;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.funcionario.application.commands.ValidarNovoPagamentoCommand;
import cv.inps.rh.funcionario.application.commands.ValidarNovoRemuneracaoCommand;
import cv.inps.rh.funcionario.application.dto.NovoPagamentoRequestDTO;
import cv.inps.rh.funcionario.application.dto.NovoRemuneracaoRequestDTO;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.DateFormatter;
import cv.inps.rh.shared.util.ValidationUtil;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class RenumeracoesWriteService {

  private static final Logger LOGGER = LoggerFactory.getLogger(RenumeracoesWriteService.class);

  private final DefinicaoRemuneracaoEntityRepository definicaoRemuneracaoEntityRepository;
  private final DefPagamentoEntityRepository defPagamentoEntityRepository;
  private final TipoMovimentoEntityRepository tipoMovimentoEntityRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final FuncionarioEntityRepository funcionarioEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final EntityManager entityManager;
  private final cv.inps.rh.shared.application.detalhe.DetalheAlteracoes detalheAlteracoes;
  private final cv.inps.rh.funcionario.application.service.detalhe.DossierCampos dossierCampos;
  private final TipoRelRemPagEntityRepository tipoRelRemPagEntityRepository;
  private final cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService eliminacaoValidacaoService;

  private static void aplicarPercentagemOuValor(DefinicaoRemuneracaoEntity e, NovoRemuneracaoRequestDTO r) {
    boolean porPercentagem = r.getPercentagem() != null && r.getPercentagem().signum() > 0;
    e.setPercentagem(porPercentagem ? r.getPercentagem() : java.math.BigDecimal.ZERO);
    e.setValor(porPercentagem ? null : r.getValor());
  }

  public SuccessResponseDTO novoRemuneracao(String funcionarioId, NovoRemuneracaoRequestDTO request) {
    validarRemuneracaoOuPagamento(request);

    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(UUID.fromString(funcionarioId));
    // Vínculo atual sem salário (FLG_SALARIO=NAO) → não há remunerações a registar.
    funcionarioRules.garantirVinculoAtualComSalario(funcionario.getUuid());
    var tipoRel = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    funcionarioRules.garantirColaboradorAtivoParaMovimentos(funcionario); // B20 (QA 27/11)
    garantirDentroDoContrato(tipoRel, request.getDataInicio());

    var remuneracao = new DefinicaoRemuneracaoEntity();
    // Por percentagem: grava só a percentagem (valor nulo), não se converte em valor.
    aplicarPercentagemOuValor(remuneracao, request);
    // Moeda opcional: quando nao vem no pedido assume-se CVE por defeito.
    remuneracao.setMoeda(
        request.getMoeda() != null && !request.getMoeda().isBlank() ? request.getMoeda() : "CVE");
    // OBS = exatamente a observação do formulário.
    remuneracao.setObs(ValidationUtil.trimToNull(request.getObservacao()));
    remuneracao.setEstado(Estado.P);
    remuneracao.setUuid(UuidCreator.getTimeOrderedEpoch());
    remuneracao.setTmId(movimentoValido(request.getMovimentoId(), TIPOS_RENDIMENTO, "rendimento"));
    remuneracao.setDataInicio(DateFormatter.stringToLocalDate(request.getDataInicio()));
    remuneracao.setDataFim(DateFormatter.stringToLocalDate(request.getDataFim()));
    remuneracao.setFunId(funcionario);
    remuneracao = definicaoRemuneracaoEntityRepository.save(remuneracao);

    var assocRem = new TipoRelRemPagEntity();
    assocRem.setTiprelId(tipoRel);
    assocRem.setRemId(remuneracao);
    tipoRelRemPagEntityRepository.save(assocRem);

    var validation = new ValidacaoEntity();
    validation.setTipoAccao(TipoAcao.INSERT.name());
    validation.setReferenciaName(Referencia.RENDIMENTO.name());
    validation.setReferenciaId(remuneracao.getId());
    validation.setReferenciaUuid(remuneracao.getUuid());
    validation.setTiprelId(tipoRel);
    validation.setEstado(Estado.P);
    validation.setUuid(UuidCreator.getTimeOrderedEpoch());
    validation.setFunId(funcionario);
    validacaoEntityRepository.save(validation);

    // Detalhe do REGISTO. Ate aqui este fluxo nao carimbava nada (so a correcao tinha auto-audit), pelo
    // que um rendimento registado e aprovado a primeira nunca teve grelha nenhuma. Com o "antes"
    // inexistente todos os campos saem INICIAL e a grelha mostra "criado com ...".
    var camposRendNovo = dossierCampos.rendimento();
    detalheAlteracoes.congelar(validation, cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_DEF_REMUNERACOES,
        camposRendNovo, detalheAlteracoes.capturar(camposRendNovo, null),
        detalheAlteracoes.capturar(camposRendNovo, remuneracao));

    return new SuccessResponseDTO(true, remuneracao.getUuid().toString(), "Remuneração registada.", List.of());
  }

  /** Mesmos tipos das listas do ecrã (ParametrizacaoService): rendimento REM/ABA, desconto PAG/IMP. */
  private static final java.util.Set<String> TIPOS_RENDIMENTO = java.util.Set.of("REM", "ABA");
  private static final java.util.Set<String> TIPOS_DESCONTO = java.util.Set.of("PAG", "IMP");

  /** B7 (QA 26/11): só movimentos ACTIVO e do tipo certo (antes aceitava qualquer id). */
  private cv.inps.rh.shared.infrastructure.persistence.entity.TipoMovimentoEntity movimentoValido(
      Long movimentoId, java.util.Set<String> tipos, String oque) {
    var tm = tipoMovimentoEntityRepository.findByIdOrThrow(movimentoId);
    if (!"ACTIVO".equalsIgnoreCase(tm.getEstado()))
      throw IgrpResponseStatusException.badRequest("O movimento indicado está inativo.");
    if (tm.getTipo() == null || !tipos.contains(tm.getTipo().toUpperCase()))
      throw IgrpResponseStatusException.badRequest("O movimento indicado não é um movimento de " + oque + ".");
    return tm;
  }

  /** B20: o movimento não pode começar depois do fim do contrato/relação laboral atual. */
  private static void garantirDentroDoContrato(cv.inps.rh.shared.infrastructure.persistence.entity.TiposRelacionamentoEntity tipoRel,
      String dataInicioStr) {
    var dataInicio = DateFormatter.stringToLocalDate(dataInicioStr);
    if (dataInicio == null || tipoRel == null) return;
    var contrato = tipoRel.getContrVinculoId();
    var fim = contrato != null ? contrato.getDataFim() : null;
    if (fim != null && dataInicio.isAfter(fim))
      throw IgrpResponseStatusException.badRequest(
          "A Data de Início não pode ser posterior ao fim do contrato (" + DateFormatter.localDateToString(fim) + ").");
  }

  public SuccessResponseDTO novoPagamento(String funcionarioId, NovoPagamentoRequestDTO request) {
    validarRemuneracaoOuPagamento(request);

    var funcionario = funcionarioEntityRepository.findByUuidOrThrow(UUID.fromString(funcionarioId));
    // Vínculo atual sem salário (FLG_SALARIO=NAO) → não há descontos a registar.
    funcionarioRules.garantirVinculoAtualComSalario(funcionario.getUuid());
    var tipoRel = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    funcionarioRules.garantirColaboradorAtivoParaMovimentos(funcionario); // B20 (QA 27/11)
    garantirDentroDoContrato(tipoRel, request.getDataInicio());

    var pagamento = new DefPagamentoEntity();
    pagamento.setPercentagem(request.getPercentagem());
    pagamento.setValor(request.getValor());
    // Moeda opcional (como no rendimento): sem valor no pedido assume-se CVE.
    pagamento.setMoeda(
        request.getMoeda() != null && !request.getMoeda().isBlank() ? request.getMoeda() : "CVE");
    pagamento.setEstado(Estado.P);
    // OBS = exatamente a observação do formulário.
    pagamento.setObs(ValidationUtil.trimToNull(request.getObservacao()));
    pagamento.setUuid(UuidCreator.getTimeOrderedEpoch());
    pagamento.setTmId(movimentoValido(request.getMovimentoId(), TIPOS_DESCONTO, "desconto"));
    pagamento.setDataInicio(DateFormatter.stringToLocalDate(request.getDataInicio()));
    pagamento.setDataFim(DateFormatter.stringToLocalDate(request.getDataFim()));
    pagamento.setFunId(funcionario);
    pagamento.setNib(ValidationUtil.sanitizeNib(request.getNib()));
    pagamento.setRhbId(ValidationUtil.ref(entityManager, BancoEntity.class, request.getBanco()));
    pagamento.setNif(request.getNif());
    pagamento.setEntId(request.getEntidade());
    pagamento = defPagamentoEntityRepository.save(pagamento);

    var assocPag = new TipoRelRemPagEntity();
    assocPag.setTiprelId(tipoRel);
    assocPag.setPagId(pagamento);
    tipoRelRemPagEntityRepository.save(assocPag);

    var validation = new ValidacaoEntity();
    validation.setTipoAccao(TipoAcao.INSERT.name());
    validation.setReferenciaName(Referencia.DESCONTO.name());
    validation.setReferenciaId(pagamento.getId());
    validation.setReferenciaUuid(pagamento.getUuid());
    validation.setTiprelId(tipoRel);
    validation.setEstado(Estado.P);
    validation.setUuid(UuidCreator.getTimeOrderedEpoch());
    validation.setFunId(funcionario);
    validacaoEntityRepository.save(validation);

    // Detalhe do REGISTO — mesma lacuna que o rendimento: so a correcao estava carimbada.
    var camposDescNovo = dossierCampos.desconto();
    detalheAlteracoes.congelar(validation, cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_DEF_PAGAMENTOS,
        camposDescNovo, detalheAlteracoes.capturar(camposDescNovo, null),
        detalheAlteracoes.capturar(camposDescNovo, pagamento));

    return new SuccessResponseDTO(true, pagamento.getUuid().toString(), "Pagamento/desconto registado.", List.of());
  }

  public SuccessResponseDTO validarNovoRemuneracao(ValidarNovoRemuneracaoCommand command) {

    var data = command.getValidarremuneracaorequest();

    var remuneracao = definicaoRemuneracaoEntityRepository.findByUuidOrThrow(UUID.fromString(command.getRemuneracaoId()));
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(remuneracao.getUuid(), Referencia.RENDIMENTO);

    // CORRIGIR (checker devolve ao maker): rendimento pendente P -> C e validação P -> C, SEM aplicar
    // payload. O maker corrige e reenvia por este mesmo endpoint com validacao=null (C -> P). Âncora =
    // remuneracao.uuid.
    if (ValidationUtil.isCorrigir(data.getValidacao())) {
      if (remuneracao.getEstado() != Estado.P
          || funcionarioRules.getValidacaoPendenteByReferenciaUuid(remuneracao.getUuid(), TipoAcao.INSERT, Referencia.RENDIMENTO).isEmpty()) {
        throw IgrpResponseStatusException.badRequest("Só é possível devolver para correção um rendimento pendente de validação.");
      }
      funcionarioRules.devolverParaCorrecao(remuneracao.getUuid(), Estado.P, Referencia.RENDIMENTO);
      remuneracao.setEstado(Estado.C);
      definicaoRemuneracaoEntityRepository.save(remuneracao);
      LOGGER.info("[CORRIGIR] RENDIMENTO devolvido para correção (remuneracao={}).", remuneracao.getUuid());
      return new SuccessResponseDTO(true, remuneracao.getUuid().toString(),
          "Rendimento devolvido para correção.", List.of());
    }

    // Guard: rendimento em correção não pode ser validado antes de reenviado pelo maker.
    if (remuneracao.getEstado() == Estado.C && data.getValidacao() != null) {
      throw IgrpResponseStatusException.badRequest(
          "Rendimento em correção: não pode ser validado. Corrija e reenvie primeiro.");
    }

    var request = data.getDados();
    // Melhoria 25: vencimento PCCS (FLG_BLOQUEAR) ou já processado → só Data Fim e OBS.
    boolean soDataFimObs = cv.inps.rh.funcionario.application.rules.MovimentoBloqueioRules.soDataFimEObs(remuneracao);
    if (!soDataFimObs) validarRemuneracaoOuPagamento(request);

    funcionarioRules.garantirEditavel(remuneracao.getEstado());
    // Estado ANTES do payload (edicao in place).
    var camposRend = dossierCampos.rendimento();
    var antesRend = detalheAlteracoes.capturar(camposRend, remuneracao);
    remuneracao.setObs(ValidationUtil.trimToNull(request.getObservacao()));
    remuneracao.setDataFim(DateFormatter.stringToLocalDate(request.getDataFim()));
    if (!soDataFimObs) {
      aplicarPercentagemOuValor(remuneracao, request);
      if (request.getMoeda() != null && !request.getMoeda().isBlank()) remuneracao.setMoeda(request.getMoeda());
      remuneracao.setTmId(tipoMovimentoEntityRepository.findByIdOrThrow(request.getMovimentoId()));
      remuneracao.setDataInicio(DateFormatter.stringToLocalDate(request.getDataInicio()));
    }

    // Maker reenvia a correção (C -> P): edições aplicadas acima; reabre para validação.
    if (remuneracao.getEstado() == Estado.C) {
      remuneracao.setEstado(Estado.P);
      var validacaoReaberta = funcionarioRules.reabrirParaValidacao(remuneracao.getUuid(), Referencia.RENDIMENTO);
      definicaoRemuneracaoEntityRepository.save(remuneracao);
      // Reenvio de correcao: funde com o detalhe existente, preservando o "antes" ORIGINAL.
      detalheAlteracoes.congelar(validacaoReaberta, cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_DEF_REMUNERACOES,
          camposRend, antesRend, detalheAlteracoes.capturar(camposRend, remuneracao));
      return new SuccessResponseDTO(true, remuneracao.getUuid().toString(),
          "Rendimento corrigido e reenviado para validação.", List.of());
    }

    if (data.getValidacao() != null) {
      if (remuneracao.getEstado() == Estado.P) {
        var novoEstado = ValidationUtil.isAprovado(data.getValidacao()) ? Estado.A : Estado.I;
        remuneracao.setEstado(novoEstado);

        var idFunc = IdentificadorUnico.from(command.getIdFuncionario());
        var funcionario = funcionarioEntityRepository.findByUuidOrThrow(idFunc.valor());

        funcionarioRules.getValidacaoPendenteByReferenciaUuid(remuneracao.getUuid(), TipoAcao.INSERT, Referencia.RENDIMENTO)
            .ifPresent(v -> {
              v.setEstado(novoEstado);
              validacaoEntityRepository.save(v);
            });
      }
    }

    definicaoRemuneracaoEntityRepository.save(remuneracao);

    return new SuccessResponseDTO(true, remuneracao.getUuid().toString(), "Remuneração actualizada.", List.of());
  }

  public SuccessResponseDTO validarNovoPagamento(ValidarNovoPagamentoCommand command) {

    var data = command.getValidarpagamentorequest();

    var pagamento = defPagamentoEntityRepository.findByUuidOrThrow(UUID.fromString(command.getPagamentoId()));
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(pagamento.getUuid(), Referencia.DESCONTO);

    // CORRIGIR (checker devolve ao maker): desconto pendente P -> C e validação P -> C, SEM aplicar
    // payload. O maker corrige e reenvia por este mesmo endpoint com validacao=null (C -> P). Âncora =
    // pagamento.uuid.
    if (ValidationUtil.isCorrigir(data.getValidacao())) {
      if (pagamento.getEstado() != Estado.P
          || funcionarioRules.getValidacaoPendenteByReferenciaUuid(pagamento.getUuid(), TipoAcao.INSERT, Referencia.DESCONTO).isEmpty()) {
        throw IgrpResponseStatusException.badRequest("Só é possível devolver para correção um desconto pendente de validação.");
      }
      funcionarioRules.devolverParaCorrecao(pagamento.getUuid(), Estado.P, Referencia.DESCONTO);
      pagamento.setEstado(Estado.C);
      defPagamentoEntityRepository.save(pagamento);
      LOGGER.info("[CORRIGIR] DESCONTO devolvido para correção (pagamento={}).", pagamento.getUuid());
      return new SuccessResponseDTO(true, pagamento.getUuid().toString(),
          "Desconto devolvido para correção.", List.of());
    }

    // Guard: desconto em correção não pode ser validado antes de reenviado pelo maker.
    if (pagamento.getEstado() == Estado.C && data.getValidacao() != null) {
      throw IgrpResponseStatusException.badRequest(
          "Desconto em correção: não pode ser validado. Corrija e reenvie primeiro.");
    }

    var request = data.getDados();
    // Melhoria 25: IUR/INPS/valor líquido PCCS (FLG_BLOQUEAR) ou já processado → só Data Fim e OBS.
    boolean soDataFimObs = cv.inps.rh.funcionario.application.rules.MovimentoBloqueioRules.soDataFimEObs(pagamento);
    if (!soDataFimObs) validarRemuneracaoOuPagamento(request);

    funcionarioRules.garantirEditavel(pagamento.getEstado());

    // Estado ANTES do payload (edicao in place).
    var camposDesc = dossierCampos.desconto();
    var antesDesc = detalheAlteracoes.capturar(camposDesc, pagamento);

    pagamento.setObs(ValidationUtil.trimToNull(request.getObservacao()));
    pagamento.setDataFim(DateFormatter.stringToLocalDate(request.getDataFim()));
    if (!soDataFimObs) {
      pagamento.setPercentagem(request.getPercentagem());
      pagamento.setValor(request.getValor());
      if (request.getMoeda() != null && !request.getMoeda().isBlank()) pagamento.setMoeda(request.getMoeda());
      pagamento.setTmId(tipoMovimentoEntityRepository.findByIdOrThrow(request.getMovimentoId()));
      pagamento.setDataInicio(DateFormatter.stringToLocalDate(request.getDataInicio()));
      pagamento.setNib(ValidationUtil.sanitizeNib(request.getNib()));
      pagamento.setRhbId(ValidationUtil.ref(entityManager, BancoEntity.class, request.getBanco()));
      pagamento.setNif(request.getNif());
      pagamento.setEntId(request.getEntidade());
    }

    // Maker reenvia a correção (C -> P): edições aplicadas acima; reabre para validação.
    if (pagamento.getEstado() == Estado.C) {
      pagamento.setEstado(Estado.P);
      var validacaoReaberta = funcionarioRules.reabrirParaValidacao(pagamento.getUuid(), Referencia.DESCONTO);
      defPagamentoEntityRepository.save(pagamento);
      // Reenvio de correcao: funde com o detalhe existente, preservando o "antes" ORIGINAL.
      detalheAlteracoes.congelar(validacaoReaberta, cv.inps.rh.funcionario.application.service.detalhe.DossierCampos.T_DEF_PAGAMENTOS,
          camposDesc, antesDesc, detalheAlteracoes.capturar(camposDesc, pagamento));
      return new SuccessResponseDTO(true, pagamento.getUuid().toString(),
          "Desconto corrigido e reenviado para validação.", List.of());
    }

    if (data.getValidacao() != null) {

      if (pagamento.getEstado() == Estado.P) {
        var novoEstado = ValidationUtil.isAprovado(data.getValidacao()) ? Estado.A : Estado.I;
        pagamento.setEstado(novoEstado);

        var idFunc = IdentificadorUnico.from(command.getIdFuncionario());
        var funcionario = funcionarioEntityRepository.findByUuidOrThrow(idFunc.valor());

        funcionarioRules.getValidacaoPendenteByReferenciaUuid(pagamento.getUuid(), TipoAcao.INSERT, Referencia.DESCONTO)
            .ifPresent(v -> {
              v.setEstado(novoEstado);
              validacaoEntityRepository.save(v);
            });
      }
    }

    defPagamentoEntityRepository.save(pagamento);

    return new SuccessResponseDTO(true, pagamento.getUuid().toString(), "Pagamento/desconto actualizado.", List.of());
  }

  private void validarRemuneracaoOuPagamento(NovoRemuneracaoRequestDTO request) {
    // Valor e percentagem são alternativos (um ou outro, conforme o tipo de movimento).
    boolean temValor = request.getValor() != null && request.getValor().signum() > 0;
    boolean temPercentagem = request.getPercentagem() != null && request.getPercentagem().signum() > 0;
    if (!temValor && !temPercentagem) {
      throw IgrpResponseStatusException.badRequest("Indique o valor ou a percentagem.");
    }
    ValidationUtil.validateValorNaoNegativo(request.getValor());
    ValidationUtil.validatePercentagem(request.getPercentagem());
    ValidationUtil.validateIntervaloData(
        DateFormatter.stringToLocalDate(request.getDataInicio()),
        DateFormatter.stringToLocalDate(request.getDataFim()));
  }
}
