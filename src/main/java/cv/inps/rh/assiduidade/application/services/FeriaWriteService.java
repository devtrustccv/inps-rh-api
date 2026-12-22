package cv.inps.rh.assiduidade.application.services;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.assiduidade.application.commands.AlterarPedidoFeriaCommand;
import cv.inps.rh.assiduidade.application.commands.EliminarPedidoFeriaCommand;
import cv.inps.rh.assiduidade.application.commands.MarcarFeriaCommand;
import cv.inps.rh.assiduidade.application.commands.ValidarPedidoFeriaCommand;
import cv.inps.rh.assiduidade.application.dto.PedidoFeriaReqDTO;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.infrastructure.mappers.DocumentoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TableName;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.application.dto.AnexoReqDTO;
import cv.inps.rh.shared.application.enums.SituacaoFalta;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.application.services.EmailService;
import cv.inps.rh.shared.domain.service.NotificacaoDestinatarioResolver;
import cv.inps.rh.shared.domain.service.NotificacaoDispatchService;
import cv.inps.rh.shared.domain.service.SaldoLockService;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoResposta;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.assiduidade.application.commands.EnviarDireitoFeriasCommand;
import lombok.RequiredArgsConstructor;
import org.flywaydb.core.internal.util.CollectionsUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import cv.inps.rh.shared.util.ValidationUtil;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FeriaWriteService implements EliminacaoRegisto {

  private static final Logger LOGGER = LoggerFactory.getLogger(FeriaWriteService.class);

  /** RH_T_FERIAS_GOZADAS.TIPO_ALTERACAO — alteração da data do gozo. */
  private static final String TIPO_ALTERACAO_DATA = "ALTERACAO_DATA";

  private final FeriasGozadasEntityRepository feriasGozadasRepository;
  private final PedidoEntityRepository pedidoRepository;
  private final FuncionarioEntityRepository funcionarioRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final AnoEntityRepository anoEntityRepository;
  private final SubstituicaoEntityRepository substituicaoRepository;
  private final AusenciaEntityRepository ausenciaRepository;
  private final ParamSituacaoEntityRepository paramSituacaoRepository;
  private final DocumentoEntityRepository documentoEntityRepository;
  private final TipoDocumentoEntityRepository tipoDocumentoEntityRepository;
  private final EmailService emailService;
  private final ResponsavelEntityRepository responsavelEntityRepository;
  private final SaldoFeriaService saldoFeriaService;
  private final DocumentoMapper documentoMapper;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final NotificacaoDispatchService notificacaoDispatchService;
  private final NotificacaoDestinatarioResolver destinatarioResolver;
  private final SaldoLockService saldoLockService;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;
  private final AssiduidadeCampos assiduidadeCampos;
  private final cv.inps.rh.shared.infrastructure.persistence.repository.FeriasEntityRepository feriasEntityRepository;


  @Transactional
  public Map<String, ?> marcarFeria(MarcarFeriaCommand command) {
    var req = command.getPedidoferiareq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados de férias ausentes");

    // O validatePedido ja le o saldo de ferias — o lock tem de vir antes dele.
    saldoLockService.lockColaborador(req.getColaborador());

    validatePedido(req);

    var funcionario = funcionarioRepository.findByUuidOrThrow(req.getColaborador());
    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());


    boolean temSubstituicao = req.getSubstituidoPor() != null;

    // Regra: substituição só permitida para férias >= 15 dias
    if (temSubstituicao && req.getNumDias() != null && req.getNumDias() < 15)
      throw IgrpResponseStatusException.badRequest("Substituição só aplicável a férias com duração igual ou superior a 15 dias");

    // Regra: substituição só permitida se colaborador ocupa um cargo (cargoId != null)
    if (temSubstituicao && tipoRelAtual.getCargoId() == null)
      throw IgrpResponseStatusException.badRequest("Substituição não aplicável: colaborador não ocupa nenhum cargo");

    exigirSemFeriasNoIntervalo(funcionario.getId(), req.getDataInicio(), req.getDataFim());

    TiposRelacionamentoEntity tipoRelAtualFuncSubstituto = null;
    if (temSubstituicao) {
      exigirSubstitutoDiferente(req.getColaborador(), req.getSubstituidoPor());
      var funcionarioSubstituto = funcionarioRepository.findByUuidOrThrow(req.getSubstituidoPor());
      tipoRelAtualFuncSubstituto = funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituto.getUuid());
      var s = new SubstituicaoEntity();
      s.setSubstituidoTiprelId(tipoRelAtual);
      s.setSubstitutoTiprelId(tipoRelAtualFuncSubstituto);
      s.setDataInicio(req.getDataInicio());
      s.setDataFim(req.getDataFim());
      s.setEstado(Estado.P);
      s.setUuid(UuidCreator.getTimeOrderedEpoch());
      substituicaoRepository.save(s);
    }

    var pedido = new PedidoEntity();
    pedido.setFunId(funcionario);
    pedido.setTipoPedido("FERIA");
    pedido.setOrigem("ASSIDUIDADE");
    // Regra: só vai para validação (DESPACHO_RH) se tiver substituição
    pedido.setEtapa(temSubstituicao ? "DESPACHO_RH" : "FINALIZADO");
    pedido.setEstado(temSubstituicao ? Estado.P.name() : Estado.A.name());
    pedido.setUuid(UuidCreator.getTimeOrderedEpoch());
    pedido = pedidoRepository.save(pedido);

    var ferias = new FeriasGozadasEntity();
    ferias.setPedidoId(pedido);
    ferias.setFunId(funcionario);
    ferias.setAnoId(resolveAno(req.getDataInicio()));
    ferias.setDataInicio(req.getDataInicio());
    ferias.setDataFim(req.getDataFim());
    ferias.setNumDia(diffDays(req.getDataInicio(), req.getDataFim()));
    ferias.setTiprelIdSubstituido(tipoRelAtualFuncSubstituto!=null ? tipoRelAtualFuncSubstituto.getId() : null);
    ferias.setObsInfoConveniencia(req.getObsConvinienciaServico());

    ferias.setDecisaoResponsavel(req.getParecer());
    ferias.setObsResponsavel(req.getObsParecer());
    ferias.setEstado(Estado.P);
    ferias.setUuid(UuidCreator.getTimeOrderedEpoch());

    ResponsavelEntity responsavel = null;
    if (req.getResponsavel()!=null) {
      responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
          () ->
              IgrpResponseStatusException.notFound("Responsável não encontrado para o funcionário " + req.getResponsavel()));
      ferias.setResponsavelId(responsavel.getId());
    }

    // Férias sem substituição ficam directamente activas
    ferias.setEstado(temSubstituicao ? Estado.P : Estado.A);
    ferias = feriasGozadasRepository.save(ferias);

    // Regra: validação RH só necessária quando há substituição (implica salário)
    if (temSubstituicao) {
      var validacao = buildValidacao(funcionario, tipoRelAtual, TipoAcao.INSERT.name(), Referencia.FERIA.name(), Estado.P);
      validacao.setReferenciaId(pedido.getId());
      validacao.setReferenciaUuid(pedido.getUuid());
      validacaoEntityRepository.save(validacao);
    } else {
      // Sem substituição: criar ausência directamente (já aprovado)
      criarAusenciaNaValidacao(ferias);
    }

    saveDocuments(req.getDocumentos(), funcionario, pedido);

    Map<String, Object> resp = new HashMap<>();
    resp.put("id", pedido.getId());
    resp.put("uuid", pedido.getUuid());
    return resp;
  }

  @Transactional
  public Map<String, ?> validarFeria(ValidarPedidoFeriaCommand command) {
    var req = command.getPedidoferiareq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados de férias ausentes");
    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador de pedido ferias é obrigatório");

    var ferias = feriasGozadasRepository.findPedidoFeria(UuidCreator.fromString(command.getPedidoId()))
        .orElseThrow(() -> IgrpResponseStatusException.of(HttpStatus.NOT_FOUND,
            "Ferias Gozadas not found for id: " + command.getPedidoId()));

    // Ciclo CORRIGIR, padrão do dossiê ("edita-no-validar", mesmo endpoint):
    //   CORRIGIR      checker devolve: férias, pedido e validação P -> C, sem aplicar o payload;
    //   validar vazio maker reenvia: aplica as correcções e reabre C -> P;
    //   SIM/NAO       só sobre férias pendentes — em C têm de ser reenviadas primeiro.
    if (ValidationUtil.isCorrigir(req.getValidar()))
      return devolverParaCorrecao(ferias);
    if (!StringUtils.hasText(req.getValidar())) {
      if (ferias.getEstado() != Estado.C)
        throw IgrpResponseStatusException.badRequest("Campo validar é obrigatório");
      return reenviarCorrecao(ferias, req);
    }
    if (ferias.getEstado() == Estado.C)
      throw IgrpResponseStatusException.badRequest(
          "Pedido de férias em correção: não pode ser validado. Corrija e reenvie primeiro.");
    if (ferias.getEstado() != Estado.P)
      throw IgrpResponseStatusException.badRequest(
          "Só é possível validar um pedido de férias pendente de validação.");

    var funcionario = ferias.getFunId();

    saldoLockService.lockColaborador(funcionario.getUuid());

    // Verificar saldo usando funcionario das ferias (colaborador pode não vir no request de validação)
    var saldoFeria = saldoFeriaService.getSaldo(funcionario.getUuid());
    if (req.getNumDias() != null && req.getNumDias() > saldoFeria)
      throw IgrpResponseStatusException.badRequest("Funcionario não tem saldo de ferias suficiente");
    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());

    var ev = EstadoValidacao.fromCodeOrThrow(req.getValidar());
    var estado = ev.equals(EstadoValidacao.SIM) ? Estado.A : Estado.I;

    ResponsavelEntity responsavel = null;
    if (req.getResponsavel()!=null) {
      responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
          () ->
              IgrpResponseStatusException.notFound("Responsável não encontrado para o funcionário " + req.getResponsavel()));
      ferias.setResponsavelId(responsavel.getId());
      ferias.setDecisaoResponsavel(req.getParecer());
    }


    ferias.setDecisaoRh(req.getValidar());
    ferias.setObsRh(req.getObsValidacao());
    ferias.setEstado(estado);
    feriasGozadasRepository.save(ferias);

    var pedido = ferias.getPedidoId();
    if (pedido != null) {
      pedido.setEstado(estado.name());
      if (estado == Estado.A) {
        pedido.setEtapa("FINALIZADO");
      }
      pedidoRepository.save(pedido);
    }

    if (estado == Estado.A) {
      ordemServicoWriteService.criar(funcionario, tipoRelAtual, req.getTipoOrdemServico());
      criarAusenciaNaValidacao(ferias);
      enviarNotificacaoValidacaoFerias(ferias, funcionario);
    }

    if (pedido != null) {
      // INSERT com recurso a UPDATE: a alteração de férias (alterarPedidoFeria) grava a validação
      // do pedido novo com TipoAcao.UPDATE. Procurar só INSERT deixava-a pendente para sempre,
      // com o pedido já validado — um fantasma na fila do checker.
      funcionarioRules.getValidacaoPendenteByReferenciaUuid(pedido.getUuid(), TipoAcao.INSERT, Referencia.FERIA)
          .or(() -> funcionarioRules.getValidacaoPendenteByReferenciaUuid(
              pedido.getUuid(), TipoAcao.UPDATE, Referencia.FERIA))
          .ifPresent(v -> {
            v.setEstado(estado);
            validacaoEntityRepository.save(v);
          });
    }

    Map<String, Object> resp = new HashMap<>();
    resp.put("id", ferias.getId());
    resp.put("uuid", ferias.getUuid());
    resp.put("estado", ferias.getEstado().name());
    return resp;
  }

  /**
   * CORRIGIR (checker): férias, pedido e validação P -> C, sem aplicar o payload. Só existe para as
   * férias que foram a validação (as com substituição); as outras ficam logo activas.
   */
  private Map<String, ?> devolverParaCorrecao(FeriasGozadasEntity ferias) {
    var pedido = ferias.getPedidoId();
    if (ferias.getEstado() != Estado.P || pedido == null || !Estado.P.name().equals(pedido.getEstado()))
      throw IgrpResponseStatusException.badRequest(
          "Só é possível devolver para correção um pedido de férias pendente de validação.");
    // INSERT (registo) ou UPDATE (alteração de férias) — o helper procura os dois.
    var validacao = funcionarioRules.devolverParaCorrecao(pedido.getUuid(), Estado.P, Referencia.FERIA);
    validacaoEntityRepository.save(validacao);

    ferias.setEstado(Estado.C);
    feriasGozadasRepository.save(ferias);
    pedido.setEstado(Estado.C.name());
    pedidoRepository.save(pedido);

    return respostaCorrecao(ferias, "Pedido de férias devolvido para correção.");
  }

  /**
   * Reenvio (maker): aplica as correcções do formulário (datas, parecer, responsável, observações,
   * anexos) e volta a pôr férias, pedido e validação em P. O saldo é verificado no SIM, como hoje.
   *
   * <p>O substituto não se troca aqui: a substituição é gravada à parte no registo e não há ligação
   * que permita actualizá-la com segurança. Para trocar de substituto, rejeitar e registar de novo.
   */
  private Map<String, ?> reenviarCorrecao(FeriasGozadasEntity ferias, PedidoFeriaReqDTO req) {
    var pedido = ferias.getPedidoId();

    if (req.getSubstituidoPor() != null) {
      var substituto = funcionarioRepository.findByUuidOrThrow(req.getSubstituidoPor());
      var tiprelSubstituto = funcionarioRules.getTipoRelacionamentoAtual(substituto.getUuid());
      if (tiprelSubstituto == null || !Objects.equals(tiprelSubstituto.getId(), ferias.getTiprelIdSubstituido()))
        throw IgrpResponseStatusException.badRequest(
            "O substituto não se altera na correção. Para trocar de substituto, rejeite o pedido e registe um novo.");
    }

    var dataInicio = req.getDataInicio() != null ? req.getDataInicio() : ferias.getDataInicio();
    var dataFim = req.getDataFim() != null ? req.getDataFim() : ferias.getDataFim();
    if (dataFim.isBefore(dataInicio))
      throw IgrpResponseStatusException.badRequest("Data de fim não pode ser anterior à data de início");
    ferias.setDataInicio(dataInicio);
    ferias.setDataFim(dataFim);
    ferias.setNumDia(diffDays(dataInicio, dataFim));
    ferias.setAnoId(resolveAno(dataInicio));

    if (req.getObsConvinienciaServico() != null)
      ferias.setObsInfoConveniencia(req.getObsConvinienciaServico());
    if (req.getParecer() != null)
      ferias.setDecisaoResponsavel(req.getParecer());
    if (req.getObsParecer() != null)
      ferias.setObsResponsavel(req.getObsParecer());
    if (req.getResponsavel() != null) {
      var responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
          () -> IgrpResponseStatusException.notFound(
              "Responsável não encontrado para o funcionário " + req.getResponsavel()));
      ferias.setResponsavelId(responsavel.getId());
    }

    ferias.setEstado(Estado.P);
    feriasGozadasRepository.save(ferias);

    saveDocuments(req.getDocumentos(), ferias.getFunId(), pedido);

    pedido.setEstado(Estado.P.name());
    pedidoRepository.save(pedido);
    validacaoEntityRepository.save(funcionarioRules.reabrirParaValidacao(pedido.getUuid(), Referencia.FERIA));

    return respostaCorrecao(ferias, "Pedido de férias corrigido e reenviado para validação.");
  }

  private Map<String, ?> respostaCorrecao(FeriasGozadasEntity ferias, String mensagem) {
    Map<String, Object> resp = new HashMap<>();
    resp.put("id", ferias.getId());
    resp.put("uuid", ferias.getUuid());
    resp.put("estado", ferias.getEstado().name());
    resp.put("mensagem", mensagem);
    return resp;
  }

  @Transactional
  public Map<String, ?> alterarPedidoFeria(AlterarPedidoFeriaCommand command) {

    var req = command.getPedidoferiaalterarreq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados de alteração de férias ausentes");

    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador do pedido é obrigatório");

    // 1. Buscar férias existentes PELO MESMO PEDIDO
    var ferias = feriasGozadasRepository
        .findPedidoFeria(UuidCreator.fromString(command.getPedidoId()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound(
            "Pedido de férias não encontrado"));

    if (ferias.getEstado() == Estado.C)
      throw IgrpResponseStatusException.badRequest(
          "Pedido de férias devolvido para correção: corrija e reenvie-o pelo formulário de validação.");
    if (ferias.getPedidoId() != null)
      eliminacaoValidacaoService.garantirSemEliminacaoPendente(ferias.getPedidoId().getUuid(), Referencia.FERIA);

    var funcionario = ferias.getFunId();

    // Alterar um pedido devolve os dias antigos e consome os novos — ler-decidir-gravar.
    saldoLockService.lockColaborador(funcionario.getUuid());
    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());

    var base = req.getFeria();
    if (base == null)
      throw IgrpResponseStatusException.badRequest("Dados da férias são obrigatórios");

    LocalDate dataInicio = base.getDataInicio() != null
        ? base.getDataInicio()
        : ferias.getDataInicio();

    LocalDate dataFim = req.getNovaDataFim() != null
        ? req.getNovaDataFim()
        : base.getDataFim();

    if (dataInicio == null || dataFim == null)
      throw IgrpResponseStatusException.badRequest("Data início e fim são obrigatórias");
    if (dataFim.isBefore(dataInicio))
      throw IgrpResponseStatusException.badRequest("Data de fim não pode ser anterior à data de início");

    // 2. Inactivar registo antigo (spec: inativa e cria novo)
    ferias.setEstado(Estado.I);
    feriasGozadasRepository.save(ferias);

    // Spec, "Alteração": ponto 1 — "Inativa RH_T_PEDIDO ANTERIOR". Sem isto o pedido
    // antigo ficava activo em paralelo com o novo.
    var pedidoAnterior = ferias.getPedidoId();
    if (pedidoAnterior != null) {
      pedidoAnterior.setEstado(Estado.I.name());
      pedidoAnterior.setEtapa("FINALIZADO");
      pedidoRepository.save(pedidoAnterior);
    }

    // F4: Inactivar ausência anterior ligada às férias antigas
    var ausenciasAnteriores = ausenciaRepository
        .findAllByReferenciaNameAndReferenciaId("RH_T_FERIAS_GOZADAS", ferias.getId());
    if (!ausenciasAnteriores.isEmpty()) {
      ausenciasAnteriores.forEach(a -> a.setEstado(Estado.I));
      ausenciaRepository.saveAll(ausenciasAnteriores);
    }

    // 3. Criar novo pedido
    var novoPedido = new PedidoEntity();
    novoPedido.setFunId(funcionario);
    novoPedido.setTipoPedido("FERIA");
    novoPedido.setOrigem("ASSIDUIDADE");
    novoPedido.setEtapa("DESPACHO_RH");
    novoPedido.setEstado(Estado.P.name());
    novoPedido.setUuid(UuidCreator.getTimeOrderedEpoch());
    novoPedido = pedidoRepository.save(novoPedido);

    // 4. Criar novo registo de férias (com referência ao antigo via feriasGozadasId)
    var novasFerias = new FeriasGozadasEntity();
    novasFerias.setPedidoId(novoPedido);
    novasFerias.setFunId(funcionario);
    novasFerias.setAnoId(ferias.getAnoId());
    novasFerias.setDataInicio(dataInicio);
    novasFerias.setDataFim(dataFim);
    novasFerias.setNumDia(diffDays(dataInicio, dataFim));
    novasFerias.setFeriasGozadasId(ferias.getId());
    novasFerias.setTipoAlteracao(TIPO_ALTERACAO_DATA);
    novasFerias.setMotivoAlteracao(req.getMotivo());
    novasFerias.setObsInfoConveniencia(base.getObsConvinienciaServico());
    novasFerias.setObsResponsavel(base.getObsParecer());
    novasFerias.setEstado(Estado.P);
    novasFerias.setUuid(UuidCreator.getTimeOrderedEpoch());

    if (base.getResponsavel() != null) {
      var responsavel = responsavelEntityRepository
          .findByFunId_Uuid(base.getResponsavel())
          .orElseThrow(() -> IgrpResponseStatusException.notFound("Responsável não encontrado"));
      novasFerias.setResponsavelId(responsavel.getId());
    }

    // O pedido antigo já está em I, por isso não conta contra si próprio.
    exigirSemFeriasNoIntervalo(funcionario.getId(), dataInicio, dataFim);
    novasFerias = feriasGozadasRepository.save(novasFerias);

    // Spec, "Alteração": ponto 3 — gravar RH_T_SUBSTITUICAO caso haja substituto.
    // Faltava por completo no fluxo de alteração.
    if (base.getSubstituidoPor() != null) {
      if (tipoRelAtual.getCargoId() == null)
        throw IgrpResponseStatusException.badRequest(
            "Substituição não aplicável: colaborador não ocupa nenhum cargo");

      exigirSubstitutoDiferente(funcionario.getUuid(), base.getSubstituidoPor());
      var funcionarioSubstituto = funcionarioRepository.findByUuidOrThrow(base.getSubstituidoPor());
      var tipoRelSubstituto = funcionarioRules.getTipoRelacionamentoAtual(funcionarioSubstituto.getUuid());

      var substituicao = new SubstituicaoEntity();
      substituicao.setSubstituidoTiprelId(tipoRelAtual);
      substituicao.setSubstitutoTiprelId(tipoRelSubstituto);
      substituicao.setDataInicio(dataInicio);
      substituicao.setDataFim(dataFim);
      substituicao.setEstado(Estado.P);
      substituicao.setUuid(UuidCreator.getTimeOrderedEpoch());
      substituicaoRepository.save(substituicao);

      novasFerias.setTiprelIdSubstituido(tipoRelSubstituto.getId());
      novasFerias = feriasGozadasRepository.save(novasFerias);
    }

    // 5. Validação de UPDATE no novo pedido
    var validacao = buildValidacao(funcionario, tipoRelAtual, TipoAcao.UPDATE.name(), Referencia.FERIA.name(), Estado.P);
    validacao.setReferenciaId(novoPedido.getId());
    validacao.setReferenciaUuid(novoPedido.getUuid());
    validacaoEntityRepository.save(validacao);

    // 6. Documentos (se houver)
    saveDocuments(base.getDocumentos(), funcionario, novoPedido);

    Map<String, Object> resp = new HashMap<>();
    resp.put("id", novoPedido.getId());
    resp.put("uuid", novoPedido.getUuid());
    resp.put("estado", novasFerias.getEstado().name());
    return resp;
  }


  /**
   * "Enviar direito" da Lista de Férias: a linha é o direito do colaborador num ano (já não um
   * pedido), por isso o envio é por colaborador + ano. Vai para o colaborador e para o seu
   * responsável (o mesmo resolver das outras notificações, sem duplicados).
   *
   * <p>Variáveis do template DIREITO_FERIAS: nome, ano, direito (do ano), gozado (do ano) e
   * saldoRestante (acumulado, como antes).</p>
   */
  @Transactional
  public Map<String, ?> enviarDireitoFerias(EnviarDireitoFeriasCommand command) {
    var uuid = cv.inps.rh.shared.util.ValidationUtil.parseUuid(command.getFuncionarioId(), "Identificador do colaborador");
    var funcionario = funcionarioRepository.findByUuidOrThrow(uuid);
    int ano = command.getAno() != null ? command.getAno() : LocalDate.now().getYear();

    var direitos = feriasEntityRepository.findAllByFunId_UuidAndAnoId_AnoOrderByIdAsc(uuid, String.valueOf(ano));
    if (direitos.isEmpty())
      throw IgrpResponseStatusException.notFound(
          "O colaborador não tem direito de férias registado em " + ano + ".");

    var anual = saldoFeriaService.detalhe(uuid, ano, null);
    var vars = Map.of(
        "nome", funcionario.getNome() != null ? funcionario.getNome() : "",
        "ano", String.valueOf(ano),
        "direito", String.valueOf(anual.direito()),
        "gozado", String.valueOf(anual.gozado()),
        "saldoRestante", String.valueOf(saldoFeriaService.getSaldo(uuid))
    );

    var destinatarios = destinatarioResolver.resolver(funcionario, List.of(
        cv.inps.rh.shared.application.constants.TipoDestinatarioNotificacao.COLABORADOR,
        cv.inps.rh.shared.application.constants.TipoDestinatarioNotificacao.RESPONSAVEL_COLABORADOR));
    if (destinatarios.isEmpty())
      throw IgrpResponseStatusException.badRequest(
          "Nem o colaborador nem o seu responsável têm email registado: o direito de férias não foi enviado.");

    var direito = direitos.getFirst();
    destinatarios.forEach(d -> notificacaoDispatchService.enviar(
        "DIREITO_FERIAS", d.email(), d.nome(),
        direito.getId(), "RH_T_FERIAS", direito.getUuid(), d.funcionario(), vars));

    var resp = new java.util.LinkedHashMap<String, Object>();
    resp.put("funcionarioId", uuid);
    resp.put("ano", ano);
    resp.put("enviado", true);
    resp.put("destinatarios", destinatarios.stream().map(d -> d.nome() + " <" + d.email() + ">").toList());
    return resp;
  }

  private void enviarNotificacaoValidacaoFerias(FeriasGozadasEntity ferias, FuncionarioEntity funcionario) {
    var emailOpt = funcionario.getContactos().stream()
        .filter(c -> "EMAIL".equalsIgnoreCase(c.getTipoContacto()))
        .map(ContactoEntity::getContacto)
        .findFirst();
    if (emailOpt.isEmpty()) {
      LOGGER.warn("Funcionário {} sem email para notificação de validação de férias", funcionario.getUuid());
      return;
    }
    int saldo = saldoFeriaService.getSaldo(funcionario.getUuid());
    var vars = Map.of(
        "nome", funcionario.getNome() != null ? funcionario.getNome() : "",
        "dataInicio", ferias.getDataInicio() != null ? ferias.getDataInicio().toString() : "",
        "dataFim", ferias.getDataFim() != null ? ferias.getDataFim().toString() : "",
        "numDias", ferias.getNumDia() != null ? ferias.getNumDia().toString() : "0",
        "saldoRestante", String.valueOf(saldo)
    );
    notificacaoDispatchService.enviar(
        "VALIDACAO_FERIAS", emailOpt.get(), funcionario.getNome(),
        ferias.getId(), "RH_T_FERIAS_GOZADAS", ferias.getUuid(), funcionario, vars);
  }

  /** Dois pedidos de férias nos mesmos dias gozavam (e descontavam) os dias duas vezes. */
  private void exigirSemFeriasNoIntervalo(Long funId, LocalDate inicio, LocalDate fim) {
    if (feriasGozadasRepository.countFeriasVivasNoIntervalo(funId, inicio, fim) > 0)
      throw IgrpResponseStatusException.badRequest(
          "O colaborador já tem férias marcadas entre " + cv.inps.rh.shared.util.DateFormatter.localDateToString(inicio)
              + " e " + cv.inps.rh.shared.util.DateFormatter.localDateToString(fim) + ".");
  }

  private static void exigirSubstitutoDiferente(java.util.UUID colaborador, java.util.UUID substituto) {
    if (Objects.equals(colaborador, substituto))
      throw IgrpResponseStatusException.badRequest("O substituto não pode ser o próprio colaborador.");
  }

  private void validatePedido(PedidoFeriaReqDTO req) {

    if (req.getColaborador() == null)
      throw IgrpResponseStatusException.badRequest("Colaborador obrigatório");
    if (req.getDataInicio() == null)
      throw IgrpResponseStatusException.badRequest("Data de início obrigatória");
    if (req.getDataFim() == null)
      throw IgrpResponseStatusException.badRequest("Data de fim obrigatória");
    // Sem isto o pedido gravava NUM_DIA negativo (calculado das datas) e o saldo subia.
    if (req.getDataFim().isBefore(req.getDataInicio()))
      throw IgrpResponseStatusException.badRequest("Data de fim não pode ser anterior à data de início");
    if (req.getNumDias() == null)
      throw IgrpResponseStatusException.badRequest("Número de dias obrigatório");

    var saldoFeria = saldoFeriaService.getSaldo(req.getColaborador());

    if (req.getNumDias() > saldoFeria)
      throw IgrpResponseStatusException.badRequest("Funcionario não tem saldo de ferias suficiente");
  }

  private AnoEntity resolveAno(LocalDate data) {
    if (data == null)
      throw IgrpResponseStatusException.badRequest("Data inválida");
    var anoStr = String.valueOf(data.getYear());
    return anoEntityRepository.findAll().stream()
        .filter(a -> anoStr.equals(a.getAno()))
        .findFirst()
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Ano não encontrado"));
  }

  private int diffDays(LocalDate inicio, LocalDate fim) {
    if (inicio == null || fim == null)
      return 0;
    var dias = 0;
    var d = inicio;
    while (!d.isAfter(fim)) {
      dias++;
      d = d.plusDays(1);
    }
    return dias;
  }

  private ValidacaoEntity buildValidacao(
      FuncionarioEntity funcionario,
      TiposRelacionamentoEntity tipoRelAtual,
      String tipoAcao,
      String referencia,
      Estado estado) {
    var v = new ValidacaoEntity();
    v.setTipoAccao(tipoAcao);
    v.setReferenciaName(referencia);
    v.setEstado(estado);
    v.setUuid(UuidCreator.getTimeOrderedEpoch());
    v.setFunId(funcionario);
    v.setTiprelId(tipoRelAtual);
    return validacaoEntityRepository.save(v);
  }

  /**
   * Regista a ausência correspondente às férias validadas.
   *
   * <p>Esta ausência não é acessória: é ela que faz o colaborador desaparecer da lista
   * de faltas no período (regra da especificação — quem está de férias tem a falta
   * justificada automaticamente). Uma falha aqui produziria faltas indevidas, por isso
   * propaga em vez de ser silenciada.
   */
  private void criarAusenciaNaValidacao(FeriasGozadasEntity ferias) {
    var params = paramSituacaoRepository.findByFlgAusenciaAndTipoAusencia(1, SituacaoFalta.FERIAS.name());
    if (params == null || params.isEmpty())
      throw IgrpResponseStatusException.badRequest(
          "Não existe parametrização de situação para FERIAS em RH_T_PARAM_SITUACAO "
              + "(FLG_AUSENCIA=1, TIPO_AUSENCIA='FERIAS') — sem ela o colaborador continuaria "
              + "a aparecer na lista de faltas durante as férias.");

    var ausencia = new AusenciaEntity();
    ausencia.setParamSitId(params.getFirst());
    ausencia.setFunId(ferias.getFunId());
    ausencia.setReferenciaName(TableName.RH_T_FERIAS_GOZADAS.name());
    ausencia.setReferenciaId(ferias.getId());
    ausencia.setObs(ferias.getFeriasGozadasId() != null ? "ALTERACAO DE FERIAS" : null);
    ausencia.setDataInicio(ferias.getDataInicio());
    ausencia.setDataFim(ferias.getDataFim());
    ausencia.setEstado(Estado.A);
    ausencia.setUuid(UuidCreator.getTimeOrderedEpoch());
    ausenciaRepository.save(ausencia);
  }


  private void saveDocuments(List<AnexoReqDTO> documentos, FuncionarioEntity funId, PedidoEntity pedido){
    // A gravação usa TableName.RH_T_FERIAS_GOZADAS (abaixo); procurar por Referencia.FERIA nunca
    // encontrava os existentes, pelo que cada edição duplicava os anexos em vez de os sincronizar.
    var anexosExistentes = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_FERIAS_GOZADAS.name(), pedido.getUuid());

    DocumentoMapper.validarAnexos(documentos);
    var sincronizados = documentoMapper.syncDocumentos(
        anexosExistentes != null ? anexosExistentes : new ArrayList<>(),
        documentos,
        TableName.RH_T_FERIAS_GOZADAS.name(),
        pedido.getId(),
        pedido.getUuid(),
        1L,
        funId);
    if (CollectionsUtils.hasItems(sincronizados)) {
      sincronizados.forEach(d -> { if (d.getUuid() == null) d.setUuid(UuidCreator.getTimeOrderedEpoch()); });
      documentoEntityRepository.saveAll(sincronizados);
    }
  }

  // ----------------------------------------------------------------
  // Eliminar (folha de transações: "Eliminar Pedido Féria. Deve passar por validação. Deve deixar
  // eliminar somente caso não tenha substituição igual ou maior a 15 dias")
  // ----------------------------------------------------------------

  /** Dias a partir dos quais as férias admitem substituição — e deixam de se poder eliminar. */
  private static final int DIAS_SUBSTITUICAO = 15;

  /**
   * Pendente (P/C): sai logo. Ativo (A): fica um pedido de eliminação para o validador decidir; até lá
   * os dias continuam gastos. Férias com substituição de 15 dias ou mais não se eliminam: a
   * substituição mexe no vencimento do substituto.
   */
  @Transactional
  public Map<String, ?> eliminarPedidoFeria(EliminarPedidoFeriaCommand command) {
    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador do pedido é obrigatório");
    var ferias = feriasGozadasRepository.findPedidoFeria(UuidCreator.fromString(command.getPedidoId()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Pedido de férias não encontrado"));

    garantirFeriasEliminaveis(ferias);
    var pedido = ferias.getPedidoId();
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(pedido.getUuid(), Referencia.FERIA);

    if (ferias.getEstado() == Estado.P || ferias.getEstado() == Estado.C) {
      eliminarFeriasAgora(ferias);
      return EliminacaoResposta.de(true, pedido.getUuid(), null);
    }

    var tiprel = funcionarioRules.getTipoRelacionamentoAtual(ferias.getFunId().getUuid());
    var validacao = eliminacaoValidacaoService.pedir(
        ferias.getFunId(), tiprel, Referencia.FERIA, pedido.getId(), pedido.getUuid(),
        AssiduidadeCampos.T_FERIAS_GOZADAS, assiduidadeCampos.ferias(), ferias);
    return EliminacaoResposta.de(false, pedido.getUuid(), validacao);
  }

  @Override
  public Referencia referencia() {
    return Referencia.FERIA;
  }

  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    var ferias = feriasGozadasRepository.findPedidoFeria(referenciaUuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Pedido de férias não encontrado"));
    if (ferias.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Estas férias já não estão ativas e não podem ser eliminadas.");
    garantirFeriasEliminaveis(ferias);
    eliminarFeriasAgora(ferias);
  }

  private void garantirFeriasEliminaveis(FeriasGozadasEntity ferias) {
    if (ferias.getPedidoId() == null)
      throw IgrpResponseStatusException.badRequest("Férias sem pedido associado.");
    if (ferias.getEstado() == Estado.E)
      throw IgrpResponseStatusException.badRequest("Este pedido de férias já foi eliminado.");
    if (ferias.getEstado() == Estado.I)
      throw IgrpResponseStatusException.badRequest(
          "Este pedido de férias está inativo (rejeitado ou substituído por uma alteração) e não pode ser eliminado.");
    if (ferias.getTiprelIdSubstituido() != null
        && (ferias.getNumDia() == null || ferias.getNumDia() >= DIAS_SUBSTITUICAO))
      throw IgrpResponseStatusException.badRequest(
          "Estas férias têm substituição de " + DIAS_SUBSTITUICAO + " dias ou mais e não podem ser eliminadas.");
  }

  /** Férias, pedido, ausência, anexos e validação do registo saem juntos: os dias voltam ao saldo. */
  private void eliminarFeriasAgora(FeriasGozadasEntity ferias) {
    saldoLockService.lockColaborador(ferias.getFunId().getUuid());

    ferias.setEstado(Estado.E);
    feriasGozadasRepository.save(ferias);

    var ausencias = ausenciaRepository
        .findAllByReferenciaNameAndReferenciaId(TableName.RH_T_FERIAS_GOZADAS.name(), ferias.getId());
    if (!ausencias.isEmpty()) {
      ausencias.forEach(a -> a.setEstado(Estado.E));
      ausenciaRepository.saveAll(ausencias);
    }

    var pedido = ferias.getPedidoId();
    var anexos = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_FERIAS_GOZADAS.name(), pedido.getUuid());
    if (anexos != null && !anexos.isEmpty()) {
      anexos.forEach(a -> a.setEstado(Estado.E));
      documentoEntityRepository.saveAll(anexos);
    }

    for (var estado : List.of(Estado.P, Estado.C))
      funcionarioRules.getValidacaoByReferenciaUuid(pedido.getUuid(), estado, TipoAcao.INSERT, Referencia.FERIA)
          .ifPresent(v -> {
            v.setEstado(Estado.E);
            validacaoEntityRepository.save(v);
          });

    pedido.setEstado(Estado.E.name());
    pedido.setEtapa("FINALIZADO");
    pedidoRepository.save(pedido);
  }

}
