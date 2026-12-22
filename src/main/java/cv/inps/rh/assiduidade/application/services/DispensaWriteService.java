package cv.inps.rh.assiduidade.application.services;

import com.github.f4b6a3.uuid.UuidCreator;
import cv.inps.rh.assiduidade.application.commands.EliminarDispensaCommand;
import cv.inps.rh.assiduidade.application.commands.MarcarDispensaCommand;
import cv.inps.rh.assiduidade.application.commands.UpdateDispensaCommand;
import cv.inps.rh.assiduidade.application.commands.ValidarDispensaCommand;
import cv.inps.rh.funcionario.application.rules.FuncionarioRules;
import cv.inps.rh.funcionario.infrastructure.mappers.DadosContratuaisMapper;
import cv.inps.rh.funcionario.infrastructure.mappers.DocumentoMapper;
import cv.inps.rh.shared.application.constants.Estado;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.application.constants.custom.TableName;
import cv.inps.rh.shared.application.constants.custom.TipoAcao;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.OrdemServicoWriteService;
import cv.inps.rh.shared.domain.service.SaldoLockService;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoResposta;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.infrastructure.persistence.entity.*;
import cv.inps.rh.shared.infrastructure.persistence.repository.*;
import cv.inps.rh.shared.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import cv.inps.rh.shared.util.ValidationUtil;

import java.util.*;

@Service
@RequiredArgsConstructor
public class DispensaWriteService implements EliminacaoRegisto {

  private final DispensaEntityRepository dispensaRepository;
  private final PedidoEntityRepository pedidoRepository;
  private final FuncionarioEntityRepository funcionarioRepository;
  private final ValidacaoEntityRepository validacaoEntityRepository;
  private final FuncionarioRules funcionarioRules;
  private final DadosContratuaisMapper dadosContratuaisMapper;
  private final DocumentoMapper documentoMapper;
  private final DocumentoEntityRepository documentoEntityRepository;
  private final AusenciaEntityRepository ausenciaEntityRepository;
  private final ParamSituacaoEntityRepository paramSituacaoEntityRepository;
  private final ResponsavelEntityRepository responsavelEntityRepository;
  private final DispensaHorasService dispensaHorasService;
  private final OrdemServicoWriteService ordemServicoWriteService;
  private final SaldoLockService saldoLockService;
  private final EliminacaoValidacaoService eliminacaoValidacaoService;
  private final AssiduidadeCampos assiduidadeCampos;



  @Transactional
  public Map<String, ?> marcarDispensa(MarcarDispensaCommand command) {
    var req = command.getDispensareq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados de dispensa ausentes");
    if (req.getColaborador() == null)
      throw IgrpResponseStatusException.badRequest("Colaborador obrigatório");
    if (req.getDataInicio() == null)
      throw IgrpResponseStatusException.badRequest("Data de início da dispensa obrigatória");
    // Fim é opcional (dispensa de um só dia), mas se vier não pode anteceder o início.
    if (req.getDataFim() != null && req.getDataFim().isBefore(req.getDataInicio()))
      throw IgrpResponseStatusException.badRequest(
          "Data de fim da dispensa não pode ser anterior à data de início");
    if (!StringUtils.hasText(req.getHoraSaida()) || !StringUtils.hasText(req.getHoraEntrada()))
      throw IgrpResponseStatusException.badRequest("Intervalo de horas obrigatório");

    // Inclui as horas agora pedidas no cálculo — a verificação anterior só olhava
    // para as já usadas, pelo que um pedido acima do direito passava sempre.
    int minutosPedidos = TimeUtils.diffMinutes(
        TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()),
        TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada()));

    if (minutosPedidos <= 0)
      throw IgrpResponseStatusException.badRequest(
          "Hora de entrada tem de ser posterior à hora de saída");

    // Antes de ler o saldo de horas: ler-decidir-gravar tem de correr sozinho por colaborador.
    saldoLockService.lockColaborador(req.getColaborador());

    dispensaHorasService.validarSaldo(
        req.getColaborador(), req.getDataInicio(), minutosPedidos, null);

    var funcionario = funcionarioRepository.findByUuidOrThrow(req.getColaborador());
    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());

    ResponsavelEntity responsavel = null;
    if (req.getResponsavel()!=null) {
      responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
      () -> IgrpResponseStatusException.notFound("Responsável não encontrado para o funcionário " + req.getResponsavel()));

    }

    var pedido = new PedidoEntity();
    pedido.setFunId(funcionario);
    pedido.setTipoPedido("DISPENSA");
    pedido.setOrigem("RH");
    pedido.setEtapa("DESPACHO_RH");
    pedido.setEstado(Estado.P.name());
    pedido.setUuid(UuidCreator.getTimeOrderedEpoch());
    pedido = pedidoRepository.save(pedido);

    var disp = new DispensaEntity();
    disp.setPedidoId(pedido);
    disp.setTiprelId(tipoRelAtual);
    disp.setTipoDispensa(req.getTipoMotivo());
    disp.setDescricaoMotivo(req.getMotivo());
    disp.setDataInicio(req.getDataInicio());
    disp.setDataFim(req.getDataFim());
    disp.setHoraInicio(TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()));
    disp.setHoraFim(TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada()));
    disp.setTotalHora(TimeUtils.diffMinutes(
        TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()),
        TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada())));
    disp.setResponsavelId(responsavel != null ? responsavel.getId() : null);
    disp.setEstado(Estado.P);
    disp.setUuid(UuidCreator.getTimeOrderedEpoch());
    disp = dispensaRepository.save(disp);

    if (req.getDocumentos() != null && !req.getDocumentos().isEmpty()) {
      java.util.List<DocumentoEntity> documentos = new java.util.ArrayList<>();
      for (var d : req.getDocumentos()) {
        if (!DocumentoMapper.anexoPreenchidoOuErro(d)) continue; // linha vazia do formulário
        var doc = documentoMapper.toEntity(
            d,
            Estado.P,
            TableName.RH_T_DISPENSA.name(),
            disp.getId(),
            disp.getUuid(),
            1L,
            funcionario);
        doc.setUuid(UuidCreator.getTimeOrderedEpoch());
        documentos.add(doc);
      }
      documentoEntityRepository.saveAll(documentos);
    }

    // A especificação de 01/08/2026 riscou o registo em RH_T_VALIDACAO para dispensa
    // (secção "Dispensa > Novo / Editar", ponto 3). O parecer do responsável e a
    // decisão do RH ficam na própria RH_T_DISPENSA.

    Map<String, Object> resp = new HashMap<>();
    resp.put("pedidoId", pedido.getId());
    resp.put("pedidoUuid", pedido.getUuid());
    resp.put("dispensaId", disp.getId());
    resp.put("dispensaUuid", disp.getUuid());
    return resp;
  }

  @Transactional
  public Map<String, ?> validarDispensa(ValidarDispensaCommand command) {
    var req = command.getDispensareq();
    if (req == null || !StringUtils.hasText(req.getValidar()))
      throw IgrpResponseStatusException.badRequest("Campo validar é obrigatório");
    // O ciclo de correção ainda não existe na assiduidade: sem este guard o CORRIGIR caía no ramo
    // da rejeição (ou rebentava na coluna de decisão, VARCHAR2(3)) — bug report QA AS-015.
    if (ValidationUtil.isCorrigir(req.getValidar()))
      throw IgrpResponseStatusException.badRequest(ValidationUtil.MSG_CORRIGIR_NAO_IMPLEMENTADO);
    if (!StringUtils.hasText(command.getPedidoId()))
      throw IgrpResponseStatusException.badRequest("Identificador do pedido é obrigatório");

    var dispensa = dispensaRepository.findByPedidoId_Uuid(UUID.fromString(command.getPedidoId()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound(
            "Dispensa não encontrada para esse pedido",
            command.getPedidoId()));

    eliminacaoValidacaoService.garantirSemEliminacaoPendente(dispensa.getUuid(), Referencia.DISPENSA);

    var pedido = dispensa.getPedidoId();
    if (pedido == null)
      throw IgrpResponseStatusException.badRequest("Pedido sem colaborador associado");

    var funcionario = pedido.getFunId();
    if (funcionario == null)
      throw IgrpResponseStatusException.badRequest("Pedido sem colaborador associado");

    // Usar funcionario do pedido (não do request — pode não vir preenchido na validação).
    // A própria dispensa é excluída da contagem: já está gravada, contá-la seria duplicar.
    int minutosDesta = TimeUtils.diffMinutes(dispensa.getHoraInicio(), dispensa.getHoraFim());
    saldoLockService.lockColaborador(funcionario.getUuid());

    dispensaHorasService.validarSaldo(
        funcionario.getUuid(), dispensa.getDataInicio(), minutosDesta, dispensa.getId());

    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());
    var ev = EstadoValidacao.fromCodeOrThrow(req.getValidar());
    var estado = ev.equals(EstadoValidacao.SIM) ? Estado.A : Estado.I;

    ResponsavelEntity responsavel = null;

    if (req.getResponsavel()!=null) {
      responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
          () -> IgrpResponseStatusException.notFound("Responsável não encontrado para o funcionário " + req.getResponsavel()));

    }

    // Atualizar campos da dispensa
    dispensa.setDecisaoResponsavel(req.getParecerResponsavel());
    dispensa.setObsResponsavel(req.getObservacaoResponsavel());
    dispensa.setObsRh(req.getObservacaoRh());
    dispensa.setDecisaoRh(req.getValidar()); // SIM ou NAO — spec: RH_T_DISPENSA.DECISAO_RH
    dispensa.setEstado(estado);
    dispensa.setResponsavelId(responsavel != null ? responsavel.getId() : null);
    dispensa.setTiprelId(tipoRelAtual);
    if (req.getDataInicio() != null) dispensa.setDataInicio(req.getDataInicio());
    if (req.getDataFim() != null) dispensa.setDataFim(req.getDataFim());
    if (StringUtils.hasText(req.getHoraSaida())) dispensa.setHoraInicio(TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()));
    if (StringUtils.hasText(req.getHoraEntrada())) dispensa.setHoraFim(TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada()));
    if (StringUtils.hasText(req.getMotivo())) dispensa.setDescricaoMotivo(req.getMotivo());

    dispensaRepository.save(dispensa);

    // Documentos
    if (req.getDocumentos() != null && !req.getDocumentos().isEmpty()) {
      List<DocumentoEntity> documentos = new ArrayList<>();
      for (var d : req.getDocumentos()) {
        if (!DocumentoMapper.anexoPreenchidoOuErro(d)) continue; // linha vazia do formulário
        var doc = documentoMapper.toEntity(
            d,
            estado,
            TableName.RH_T_DISPENSA.name(),
            dispensa.getId(),
            dispensa.getUuid(),
            1L,
            funcionario
        );
        doc.setUuid(UuidCreator.getTimeOrderedEpoch());
        documentos.add(doc);
      }
      documentoEntityRepository.saveAll(documentos);
    }

    // Propagar estado para anexos existentes da dispensa
    var anexosExistentes = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DISPENSA.name(), dispensa.getUuid());
    if (anexosExistentes != null && !anexosExistentes.isEmpty()) {
      anexosExistentes.forEach(a -> a.setEstado(estado));
      documentoEntityRepository.saveAll(anexosExistentes);
    }

    // Criar ausência quando validação for SIM (estado A)
    if (estado == Estado.A) {
      ordemServicoWriteService.criar(funcionario, tipoRelAtual, req.getTipoOrdemServico());
      var paramsDispensa = paramSituacaoEntityRepository.findByFlgAusenciaAndTipoAusencia(1, "DISPENSA");
      if (paramsDispensa != null && !paramsDispensa.isEmpty()) {
        ParamSituacaoEntity param = paramsDispensa.getFirst();
        var ausencia = new AusenciaEntity();
        ausencia.setFunId(funcionario);
        ausencia.setParamSitId(param);
        ausencia.setReferenciaName(TableName.RH_T_DISPENSA.name());
        ausencia.setReferenciaId(dispensa.getId());
        ausencia.setObs(dispensa.getTipoDispensa());
        ausencia.setDataInicio(dispensa.getDataInicio());
        ausencia.setDataFim(dispensa.getDataFim() != null ? dispensa.getDataFim() : dispensa.getDataInicio());
        var minutos = TimeUtils.diffMinutes(dispensa.getHoraInicio(), dispensa.getHoraFim());
        ausencia.setHora(minutos);
        ausencia.setEstado(Estado.A);
        ausencia.setUuid(UuidCreator.getTimeOrderedEpoch());
        ausenciaEntityRepository.save(ausencia);
      }
    }

    // Atualizar estado do pedido. A etapa fecha em FINALIZADO nos dois sentidos — antes ficava
    // eternamente em DESPACHO_RH, mesmo depois de despachada.
    pedido.setEstado(estado.name());
    pedido.setEtapa("FINALIZADO");
    pedidoRepository.save(pedido);

    Map<String, Object> resp = new HashMap<>();
    resp.put("id", dispensa.getId());
    resp.put("estado", dispensa.getEstado().name()); // mantido .name() se Estado for enum
    return resp;
  }


  @Transactional
  public Map<String, ?> updateDispensa(UpdateDispensaCommand command) {

    var req = command.getDispensareq();
    if (req == null)
      throw IgrpResponseStatusException.badRequest("Dados de dispensa ausentes");
    if (!StringUtils.hasText(command.getDispensaId()))
      throw IgrpResponseStatusException.badRequest("Identificador da Dispensa é obrigatório");

    var dispensa = dispensaRepository.findByUuid(UUID.fromString(command.getDispensaId()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Dispensa nao encontrada",
            command.getDispensaId()));

    eliminacaoValidacaoService.garantirSemEliminacaoPendente(dispensa.getUuid(), Referencia.DISPENSA);

    var pedido = dispensa.getPedidoId();
    if (pedido == null)
      throw IgrpResponseStatusException.badRequest("Pedido sem colaborador associado");

    var funcionario = pedido.getFunId();
    if (funcionario == null)
      throw IgrpResponseStatusException.badRequest("Pedido sem colaborador associado");

    var tipoRelAtual = funcionarioRules.getTipoRelacionamentoAtual(funcionario.getUuid());

    // Valida o saldo com as horas novas, excluindo esta dispensa da contagem do mês.
    var novaData = req.getDataInicio() != null ? req.getDataInicio() : dispensa.getDataInicio();
    var novoInicio = StringUtils.hasText(req.getHoraSaida())
        ? TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()) : dispensa.getHoraInicio();
    var novoFim = StringUtils.hasText(req.getHoraEntrada())
        ? TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada()) : dispensa.getHoraFim();

    int minutosPedidos = TimeUtils.diffMinutes(novoInicio, novoFim);
    if (minutosPedidos <= 0)
      throw IgrpResponseStatusException.badRequest(
          "Hora de entrada tem de ser posterior à hora de saída");

    saldoLockService.lockColaborador(funcionario.getUuid());

    dispensaHorasService.validarSaldo(
        funcionario.getUuid(), novaData, minutosPedidos, dispensa.getId());

    ResponsavelEntity responsavel = null;
    if (req.getResponsavel()!=null) {
      responsavel = responsavelEntityRepository.findByFunId_Uuid(req.getResponsavel()).orElseThrow(
          () -> IgrpResponseStatusException.notFound("Responsável não encontrado para o funcionário " + req.getResponsavel()));

    }
    // Atualizar campos da dispensa
    dispensa.setDecisaoResponsavel(req.getParecerResponsavel());
    dispensa.setObsResponsavel(req.getObservacaoResponsavel());
    dispensa.setObsRh(req.getObservacaoRh());
    dispensa.setResponsavelId(responsavel != null ? responsavel.getId() : null);
    dispensa.setEstado(Estado.P);
    dispensa.setTiprelId(tipoRelAtual);
    if (req.getDataInicio() != null) dispensa.setDataInicio(req.getDataInicio());
    if (req.getDataFim() != null) dispensa.setDataFim(req.getDataFim());
    if (StringUtils.hasText(req.getHoraSaida())) dispensa.setHoraInicio(TimeUtils.hhmmToIntervalFormat(req.getHoraSaida()));
    if (StringUtils.hasText(req.getHoraEntrada())) dispensa.setHoraFim(TimeUtils.hhmmToIntervalFormat(req.getHoraEntrada()));
    if (StringUtils.hasText(req.getMotivo())) dispensa.setDescricaoMotivo(req.getMotivo());
    // Recalcular TOTAL_HORA se horas foram alteradas
    if (dispensa.getHoraInicio() != null && dispensa.getHoraFim() != null)
      dispensa.setTotalHora(TimeUtils.diffMinutes(dispensa.getHoraInicio(), dispensa.getHoraFim()));

    dispensaRepository.save(dispensa);

    // Documentos - substituição/sincronização
    var anexosExistentes = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DISPENSA.name(), dispensa.getUuid());
    DocumentoMapper.validarAnexos(req.getDocumentos());
    var sincronizados = documentoMapper.syncDocumentos(
        anexosExistentes != null ? anexosExistentes : new ArrayList<>(),
        req.getDocumentos(),
        TableName.RH_T_DISPENSA.name(),
        dispensa.getId(),
        dispensa.getUuid(),
        1L,
        funcionario);
    if (sincronizados != null && !sincronizados.isEmpty()) {
      sincronizados.forEach(d -> { if (d.getUuid() == null) d.setUuid(UuidCreator.getTimeOrderedEpoch()); });
      documentoEntityRepository.saveAll(sincronizados);
    }

    // Atualizar pedido
    pedido.setEstado(Estado.P.name());
    pedidoRepository.save(pedido);

    Map<String, Object> resp = new HashMap<>();
    resp.put("id", dispensa.getId());
    resp.put("estado", dispensa.getEstado()); // sem .name() se já for String
    return resp;
  }



  // ----------------------------------------------------------------
  // Eliminar (folha de transações: "Eliminar Dispensa. Deve passar por validação")
  // ----------------------------------------------------------------

  /**
   * Pendente (P/C): ainda não foi despachada, sai logo. Validada (A): fica um pedido de eliminação
   * para o validador decidir; até lá a dispensa continua a contar. Rejeitada ou eliminada não se mexe.
   */
  @Transactional
  public Map<String, ?> eliminarDispensa(EliminarDispensaCommand command) {
    if (!StringUtils.hasText(command.getDispensaId()))
      throw IgrpResponseStatusException.badRequest("Identificador da Dispensa é obrigatório");
    var dispensa = dispensaRepository.findByUuid(UUID.fromString(command.getDispensaId()))
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Dispensa nao encontrada",
            command.getDispensaId()));

    garantirEliminavel(dispensa);
    eliminacaoValidacaoService.garantirSemEliminacaoPendente(dispensa.getUuid(), Referencia.DISPENSA);

    if (dispensa.getEstado() == Estado.P || dispensa.getEstado() == Estado.C) {
      eliminarAgora(dispensa);
      return EliminacaoResposta.de(true, dispensa.getUuid(), null);
    }

    var funcionario = dispensa.getPedidoId() != null ? dispensa.getPedidoId().getFunId() : null;
    var pedido = eliminacaoValidacaoService.pedir(
        funcionario, dispensa.getTiprelId(), Referencia.DISPENSA, dispensa.getId(), dispensa.getUuid(),
        AssiduidadeCampos.T_DISPENSA, assiduidadeCampos.dispensa(), dispensa);
    return EliminacaoResposta.de(false, dispensa.getUuid(), pedido);
  }

  @Override
  public Referencia referencia() {
    return Referencia.DISPENSA;
  }

  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    var dispensa = dispensaRepository.findByUuid(referenciaUuid)
        .orElseThrow(() -> IgrpResponseStatusException.notFound("Dispensa nao encontrada", String.valueOf(referenciaUuid)));
    if (dispensa.getEstado() != Estado.A)
      throw IgrpResponseStatusException.badRequest("Esta dispensa já não está ativa e não pode ser eliminada.");
    eliminarAgora(dispensa);
  }

  private void garantirEliminavel(DispensaEntity dispensa) {
    if (dispensa.getEstado() == Estado.E)
      throw IgrpResponseStatusException.badRequest("Esta dispensa já foi eliminada.");
    if (dispensa.getEstado() == Estado.I)
      throw IgrpResponseStatusException.badRequest(
          "Esta dispensa foi rejeitada no despacho e não pode ser eliminada.");
  }

  /** Dispensa, pedido, anexos e ausência saem juntos: as horas deixam de contar no saldo do mês. */
  private void eliminarAgora(DispensaEntity dispensa) {
    dispensa.setEstado(Estado.E);
    dispensaRepository.save(dispensa);

    var anexos = documentoEntityRepository
        .findAllByReferenciaNameAndReferenciaUuid(TableName.RH_T_DISPENSA.name(), dispensa.getUuid());
    if (anexos != null && !anexos.isEmpty()) {
      anexos.forEach(a -> a.setEstado(Estado.E));
      documentoEntityRepository.saveAll(anexos);
    }

    var ausencias = ausenciaEntityRepository
        .findAllByReferenciaNameAndReferenciaId(TableName.RH_T_DISPENSA.name(), dispensa.getId());
    if (ausencias != null && !ausencias.isEmpty()) {
      ausencias.forEach(a -> a.setEstado(Estado.E));
      ausenciaEntityRepository.saveAll(ausencias);
    }

    var pedido = dispensa.getPedidoId();
    if (pedido != null) {
      pedido.setEstado(Estado.E.name());
      pedido.setEtapa("FINALIZADO");
      pedidoRepository.save(pedido);
    }
  }

}
