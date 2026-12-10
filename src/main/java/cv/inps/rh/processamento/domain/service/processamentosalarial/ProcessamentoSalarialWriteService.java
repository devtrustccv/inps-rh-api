package cv.inps.rh.processamento.domain.service.processamentosalarial;

import cv.inps.rh.processamento.application.constants.TipoValidacaoProcessamentoSalarial;
import cv.inps.rh.processamento.application.dto.ProcessamentoSalarioRequestDTO;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.CabimentoApi;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.ProcessarSalarioApi;
import cv.inps.rh.processamento.domain.service.processamentosalarial.api.model.OperationOutcomeResponse;
import cv.inps.rh.shared.application.events.NotificationEvent;
import cv.inps.rh.shared.application.services.IAMUserProfileService;
import cv.inps.rh.shared.config.ApplicationAuditorAware;
import cv.inps.rh.shared.domain.events.EventPublisher;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.infrastructure.persistence.entity.IAMUserProfileEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.ProcessamentoSalarialEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.ProcessamentoSalarialEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.TiposRelacionamentoEntityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import oracle.jdbc.OracleCallableStatement;
import oracle.jdbc.OracleConnection;
import oracle.jdbc.OracleTypes;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Year;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessamentoSalarialWriteService {

  private static final DateTimeFormatter FORMATO_DATA_SERVICO_FINANCEIRO = DateTimeFormatter.ofPattern("dd-MM-yyyy");

  private static final int MAX_MOTIVO_ESTORNO = 100;
  private static final String ESTADO_CABIMENTO_ANULADO = "ANULADO";
  private static final Set<String> ESTADOS_CABIMENTO_AUTORIZADO =
      Set.of("AUTORIZADO", "EM_PAGAMENTO", "EMITIDO", "PAGO_PARCIAL", "PAGO");

  private final TiposRelacionamentoEntityRepository tiposRelacionamentoEntityRepository;
  private final ProcessamentoSalarialEntityRepository processamentoSalarialEntityRepository;
  private final DataSource dataSource;
  private final JdbcTemplate jdbcTemplate;
  private final ApplicationAuditorAware applicationAuditorAware;
  private final IAMUserProfileService iamUserProfileService;
  private final ProcessarSalarioApi processarSalarioApi;
  private final CabimentoApi cabimentoApi;
  private final EventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;

  @Transactional
  public void removerFuncionariosProcessados(List<String> funcionariosIds) {
    setFlgProcessa(funcionariosIds, 0);
  }

  // Reverte a exclusão: volta a marcar os funcionários indicados como aptos
  // a processar (RH_T_TIPOS_RELACIONAMENTO.FLG_PROCESSA = 1). Sem isto, o
  // ecrã "Marcar Funcionário Para Não Processar" não tinha forma de
  // reincluir quem já estava excluído.
  @Transactional
  public void incluirFuncionariosProcessados(List<String> funcionariosIds) {
    setFlgProcessa(funcionariosIds, 1);
  }

  private void setFlgProcessa(List<String> funcionariosIds, int flgProcessa) {
    var ids = funcionariosIds.stream().map(UUID::fromString).toList();

    var relations = tiposRelacionamentoEntityRepository.findRelacionamentosAtuaisByFuncionarioUuids(ids);
    if (relations.isEmpty())
      return;

    relations.forEach(r -> r.setFlgProcessa(flgProcessa));
    tiposRelacionamentoEntityRepository.saveAll(relations);
  }

  @Transactional
  public String eliminarProcessamento(List<Long> ids) {

    var invalidStatus = List.of(
        StatusProcessamento.PROCESSADO.name(),
        StatusProcessamento.ERRO_PROCESSAMENTO.name()
    );

    var invalidValuesToBeEliminated = processamentoSalarialEntityRepository.findAllById(ids)
        .stream()
        .map(ProcessamentoSalarialEntity::getEstado)
        .filter(Objects::nonNull)
        .filter(obj -> !invalidStatus.contains(obj))
        .toList();
    if (!invalidValuesToBeEliminated.isEmpty())
      return "Existem registos que nao podem ser eliminados nestes estados: %s".formatted(invalidValuesToBeEliminated.toString());

    var processingIds = ids.stream()
        .map(String::valueOf)
        .toArray(String[]::new);

    return jdbcTemplate.execute((Connection con) -> {

      var oracleCon = con.unwrap(OracleConnection.class);

      var stmt = (OracleCallableStatement) oracleCon.prepareCall("{ call RH_PROCESSAMENTO_SALARIAL_DB.ELIMINAR_PROCESSAMENTO(?, ?) }");

      stmt.setPlsqlIndexTable(
          1,
          processingIds,
          processingIds.length,
          processingIds.length,
          OracleTypes.VARCHAR,
          4000
      );

      stmt.registerOutParameter(2, Types.VARCHAR);

      stmt.execute();

      return stmt.getString(2);
    });
  }

  /**
   * Validação provisória (processamentos em PROCESSADO) ou definitiva (em VALIDADO_PROVISORIO).
   *
   * <p>{@code validar} = NAO (rejeitar) ou CORRIGIR (retificação): o processamento regressa à etapa
   * anterior — a provisória volta ao Processamento e a definitiva à Validação Provisória (estado
   * PROCESSADO) — e os intervenientes dessa etapa são notificados com o motivo. A observação é
   * obrigatória nesse caso. Sem {@code validar} (ou SIM) valida, como antes.</p>
   */
  @Transactional
  public void validar(List<Long> ids, TipoValidacaoProcessamentoSalarial tipoValidacao,
                      String validar, String observacao) {

    if (Objects.isNull(tipoValidacao))
      throw IgrpResponseStatusException.badRequest("Para validar deve indicar o tipo de validacao: [DEFINITIVO, PROVISORIO]");

    var isDefinitivo = TipoValidacaoProcessamentoSalarial.DEFINITIVO.equals(tipoValidacao);
    var statusPesquisa = isDefinitivo ? StatusProcessamento.VALIDADO_PROVISORIO : StatusProcessamento.PROCESSADO;
    var statusRegisto = isDefinitivo ? StatusProcessamento.VALIDADO_DEFINITIVO : StatusProcessamento.VALIDADO_PROVISORIO;

    var decisao = StringUtils.hasText(validar) ? validar.trim().toUpperCase() : "SIM";
    if (!"SIM".equals(decisao)) {
      devolverAEtapaAnterior(ids, isDefinitivo, statusPesquisa, decisao, observacao);
      return;
    }

    var processes = processamentoSalarialEntityRepository.findAllById(ids);
    var username = applicationAuditorAware.getCurrentSubjectName();
    var updatedRows = processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
        ids,
        List.of(statusPesquisa.name()),
        statusRegisto.name(),
        isDefinitivo ? null : username,
        isDefinitivo ? username : null,
        null,
        null
    );
    if (updatedRows != ids.size())
      throw IgrpResponseStatusException.badRequest(
          "Só é possível validar processamentos no estado \"%s\" (que ainda não foram validados)."
              .formatted(statusPesquisa.name()));

    publicarNotificacoes(
        processes,
        isDefinitivo ? ProcessamentoSalarialEntity::getUserValidProv : ProcessamentoSalarialEntity::getCreatedBy,
        isDefinitivo ? "Validação definitiva" : "Validação provisória"
    );
  }

  /**
   * Rejeição ou pedido de retificação na validação: provisória → fica em PROCESSADO (etapa
   * Processamento, para corrigir/reprocessar) e notifica quem processou; definitiva → volta a
   * PROCESSADO (etapa Validação Provisória) e notifica quem validou provisoriamente.
   */
  private void devolverAEtapaAnterior(List<Long> ids, boolean isDefinitivo,
                                      StatusProcessamento statusPesquisa, String decisao, String observacao) {

    if (!"NAO".equals(decisao) && !"CORRIGIR".equals(decisao))
      throw IgrpResponseStatusException.badRequest("Decisão de validação inválida: " + decisao
                                                   + ". Valores aceites: SIM, NAO, CORRIGIR.");
    if (!StringUtils.hasText(observacao))
      throw IgrpResponseStatusException.badRequest(
          "A Observação é obrigatória quando não valida: indique a justificação da retificação ou da não aprovação.");

    var processes = processamentoSalarialEntityRepository.findAllById(ids);
    var foraDoEstado = processes.stream()
        .filter(p -> !statusPesquisa.name().equals(p.getEstado()))
        .map(ProcessamentoSalarialEntity::getId)
        .toList();
    if (processes.size() != ids.size() || !foraDoEstado.isEmpty())
      throw IgrpResponseStatusException.badRequest(
          "Só é possível validar processamentos no estado \"%s\" (que ainda não foram validados)."
              .formatted(statusPesquisa.name()));

    if (isDefinitivo) {
      processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
          ids, List.of(statusPesquisa.name()), StatusProcessamento.PROCESSADO.name(),
          null, null, null, null);
    }

    var acao = ("NAO".equals(decisao) ? "Não aprovação" : "Pedido de retificação")
               + (isDefinitivo ? " na validação definitiva" : " na validação provisória")
               + " — devolvido à etapa " + (isDefinitivo ? "Validação Provisória" : "Processamento")
               + ". Motivo: " + observacao.trim();
    publicarNotificacoes(
        processes,
        isDefinitivo ? ProcessamentoSalarialEntity::getUserValidProv : ProcessamentoSalarialEntity::getCreatedBy,
        acao
    );
  }

  @Transactional
  public void retroceder(List<Long> ids) {

    var processes = processamentoSalarialEntityRepository.findAllById(ids);
    var provisionalRows = processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
        ids,
        List.of(StatusProcessamento.VALIDADO_PROVISORIO.name()),
        StatusProcessamento.PROCESSADO.name(),
        null,
        null,
        null,
        null
    );
    var definitiveRows = processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
        ids,
        List.of(StatusProcessamento.VALIDADO_DEFINITIVO.name()),
        StatusProcessamento.VALIDADO_PROVISORIO.name(),
        null,
        null,
        null,
        null
    );
    if (provisionalRows + definitiveRows != ids.size())
      throw IgrpResponseStatusException.badRequest("Processos a serem retrocedidos devem estar nos estados de validaçao provisório ou definitivo");

    publicarNotificacoes(
        processes,
        process -> StatusProcessamento.VALIDADO_DEFINITIVO.name().equals(process.getEstado())
            ? process.getUserValidDef()
            : process.getUserValidProv(),
        "Retrocesso"
    );
  }

  /**
   * Cabimenta processo a processo, sem transação envolvente: o serviço financeiro recusa cabimentar
   * duas vezes o mesmo processo, por isso cada cabimento aceite tem de ficar registado mesmo que um
   * dos seguintes falhe.
   */
  public void cabimentar(List<Long> ids) {

    var processes = processamentoSalarialEntityRepository.findByIdInAndEstado(
        ids,
        StatusProcessamento.VALIDADO_DEFINITIVO.name()
    );
    if (processes.size() != ids.size())
      throw IgrpResponseStatusException.badRequest("Existem processos que não se encontram Validados definitivamente");

    var username = applicationAuditorAware.getCurrentSubjectName();

    var mensagemProcedimento = executarCabimentarProcessamento(ids, username);
    if (StringUtils.hasText(mensagemProcedimento))
      throw IgrpResponseStatusException.badRequest(mensagemProcedimento);

    var cabimentados = new ArrayList<ProcessamentoSalarialEntity>();

    try {
      if (processarSalarioApi.isEnableCabimentation()) {
        for (var process : processes) {
          cabimentarNoServicoFinanceiro(process);
          transactionTemplate.executeWithoutResult(_ -> marcarComoCabimentado(process.getId(), username));
          cabimentados.add(process);
        }
      }
    } finally {
      publicarNotificacoes(
          processarSalarioApi.isEnableCabimentation() ? cabimentados : processes,
          ProcessamentoSalarialEntity::getUserValidDef,
          "Cabimento"
      );
    }
  }

  private String executarCabimentarProcessamento(List<Long> ids, String username) {
    var processingIds = ids.stream()
        .map(String::valueOf)
        .toArray(String[]::new);

    return jdbcTemplate.execute((Connection con) -> {

      var oracleCon = con.unwrap(OracleConnection.class);

      try (var stmt = (OracleCallableStatement) oracleCon.prepareCall(
          "{ call RH_PROCESSAMENTO_SALARIAL_DB.CABIMENTAR_PROCESSAMENTO(?, ?, ?, ?) }")) {

        stmt.setPlsqlIndexTable(
            1,
            processingIds,
            processingIds.length,
            processingIds.length,
            OracleTypes.VARCHAR,
            4000
        );
        stmt.setInt(2, Year.now(ZoneId.systemDefault()).getValue());
        stmt.setString(3, username);
        stmt.registerOutParameter(4, Types.VARCHAR);
        stmt.execute();

        return stmt.getString(4);
      }
    });
  }

  /**
   * A data de pagamento segue a regra do procedimento CABIMENTAR_PROCESSAMENTO:
   * dois dias antes do fim do mês do processamento.
   */
  private void cabimentarNoServicoFinanceiro(ProcessamentoSalarialEntity process) {

    var dataPagamento = process.getDataDe()
        .with(TemporalAdjusters.lastDayOfMonth())
        .minusDays(2)
        .format(FORMATO_DATA_SERVICO_FINANCEIRO);

    OperationOutcomeResponse outcome;
    try {
      outcome = processarSalarioApi.processarCabimento(String.valueOf(process.getId()), dataPagamento);
    } catch (RestClientException exception) {
      log.error("Unable to reach the financial service to cabimentar process {}", process.getId(), exception);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY,
          "Não foi possível contactar o serviço financeiro para efectuar a cabimentação"
      );
    }

    if (outcome == null || !outcome.isSuccess())
      throw IgrpResponseStatusException.badRequest(
          "O serviço financeiro recusou o cabimento do processamento %d: %s"
              .formatted(process.getId(), outcome == null ? "sem resposta" : outcome.diagnostics()));
  }

  private void marcarComoCabimentado(Long id, String username) {
    processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
        List.of(id),
        List.of(StatusProcessamento.VALIDADO_DEFINITIVO.name()),
        StatusProcessamento.CABIMENTADO.name(),
        null,
        null,
        username,
        null
    );
  }

  public void autorizar(List<Long> ids) {

    var username = applicationAuditorAware.getCurrentSubjectName();
    var processes = findCabimentados(ids);
    var utilizadorSigof = processarSalarioApi.isEnableCabimentation() ? resolverUtilizadorSigof(username) : null;

    executarUmAUm(processes, "Autorização", process -> {
      if (processarSalarioApi.isEnableCabimentation())
        autorizarNoServicoFinanceiro(process, utilizadorSigof);
      transactionTemplate.executeWithoutResult(_ -> processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
          List.of(process.getId()),
          List.of(StatusProcessamento.CABIMENTADO.name()),
          StatusProcessamento.AUTORIZADO.name(),
          null,
          null,
          null,
          username
      ));
    });
  }

  public void eliminarCabimento(List<Long> ids, String motivo) {

    var processes = findCabimentados(ids);
    if (processarSalarioApi.isEnableCabimentation()
        && (!StringUtils.hasText(motivo) || motivo.trim().length() > MAX_MOTIVO_ESTORNO))
      throw IgrpResponseStatusException.badRequest(
          "Para eliminar o cabimento indique o motivo na Observação (até %d caracteres).".formatted(MAX_MOTIVO_ESTORNO));

    executarUmAUm(processes, "Eliminação do cabimento", process -> {
      if (processarSalarioApi.isEnableCabimentation())
        estornarNoServicoFinanceiro(process, motivo.trim());
      transactionTemplate.executeWithoutResult(_ -> {
        processamentoSalarialEntityRepository.atualizarEstadoEUtilizadores(
            List.of(process.getId()),
            List.of(StatusProcessamento.CABIMENTADO.name()),
            StatusProcessamento.VALIDADO_DEFINITIVO.name(),
            null,
            null,
            null,
            null
        );
        processamentoSalarialEntityRepository.limparCabimento(process.getId());
      });
    });
  }

  private List<ProcessamentoSalarialEntity> findCabimentados(List<Long> ids) {
    var processes = processamentoSalarialEntityRepository.findByIdInAndEstado(
        ids,
        StatusProcessamento.CABIMENTADO.name()
    );
    if (processes.size() != ids.size())
      throw IgrpResponseStatusException.badRequest("Existem processos que não se encontram no estado Cabimentado");

    if (processarSalarioApi.isEnableCabimentation()) {
      var semCabimento = processes.stream()
          .filter(process -> process.getCab1Id() == null)
          .map(ProcessamentoSalarialEntity::getId)
          .toList();
      if (!semCabimento.isEmpty())
        throw IgrpResponseStatusException.badRequest(
            "Processamentos sem número de cabimento: %s".formatted(semCabimento));
    }
    return processes;
  }

  /**
   * Processo a processo, sem transação envolvente: o que o serviço financeiro já aceitou tem de ficar registado mesmo
   * que um dos processos seguintes falhe.
   */
  private void executarUmAUm(List<ProcessamentoSalarialEntity> processes, String nomeAcao,
                             Consumer<ProcessamentoSalarialEntity> acao) {
    var concluidos = new ArrayList<ProcessamentoSalarialEntity>();
    try {
      for (var process : processes) {
        acao.accept(process);
        concluidos.add(process);
      }
    } finally {
      publicarNotificacoes(concluidos, ProcessamentoSalarialEntity::getUserCabimento, nomeAcao);
    }
  }

  /**
   * Uma recusa é aceite se o cabimento já estiver autorizado: a tentativa anterior chegou ao serviço
   * financeiro mas não ficou registada aqui.
   */
  private void autorizarNoServicoFinanceiro(ProcessamentoSalarialEntity process, String utilizadorSigof) {
    var resultado = cabimentoApi.autorizar(process.getCab1Id(), utilizadorSigof);
    if (!resultado.sucesso() && !ESTADOS_CABIMENTO_AUTORIZADO.contains(estadoDoCabimento(process)))
      throw IgrpResponseStatusException.badRequest(
          "O serviço financeiro recusou a autorização do processamento %d: %s"
              .formatted(process.getId(), resultado.mensagem()));
  }

  /**
   * Uma recusa é aceite se o cabimento já estiver anulado, pela mesma razão da autorização.
   */
  private void estornarNoServicoFinanceiro(ProcessamentoSalarialEntity process, String motivo) {
    var resultado = cabimentoApi.estornar(process.getCab1Id(), motivo);
    if (!resultado.sucesso() && !ESTADO_CABIMENTO_ANULADO.equals(estadoDoCabimento(process)))
      throw IgrpResponseStatusException.badRequest(
          "O serviço financeiro recusou o estorno do cabimento do processamento %d: %s"
              .formatted(process.getId(), resultado.mensagem()));
  }

  private String estadoDoCabimento(ProcessamentoSalarialEntity process) {
    return cabimentoApi.consultarEstado(process.getCab1Id()).estado();
  }

  private String resolverUtilizadorSigof(String username) {
    return iamUserProfileService.resolverPerfil(username)
        .map(IAMUserProfileEntity::getUserIdOld)
        .map(String::trim)
        .filter(id -> id.matches("\\d+"))
        .orElseThrow(() -> IgrpResponseStatusException.badRequest(
            "O utilizador atual não tem id do SIGOF associado, necessário para autorizar o cabimento"));
  }

  public String processarSalario(ProcessamentoSalarioRequestDTO request) {

    if (request.getDataInicio() != null && request.getDataFim() != null
        && request.getDataFim().isBefore(request.getDataInicio()))
      throw IgrpResponseStatusException.badRequest("Data Fim não pode ser anterior à Data Início.");

    var formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    var startDate = request.getDataInicio() != null
        ? request.getDataInicio().format(formatter)
        : null;

    var endDate = request.getDataFim() != null
        ? request.getDataFim().format(formatter)
        : null;

    var direccaoIds = request.getDireccaoId() != null ? request.getDireccaoId() : List.<Long>of();

    if (request.getRelacionamentoId() != null && direccaoIds.isEmpty()) {
      direccaoIds = tiposRelacionamentoEntityRepository
          .findDirecaoIdDaMobilidade(request.getRelacionamentoId())
          .map(List::of)
          .orElse(List.of());
      if (direccaoIds.isEmpty()) {
        throw IgrpResponseStatusException.badRequest(
            "O colaborador indicado não tem direção (mobilidade) associada: indique o centro de custo.");
      }
    }

    var ccIds = direccaoIds
        .stream()
        .map(String::valueOf)
        .toArray(String[]::new);

    if (ccIds.length == 0)
      ccIds = new String[]{null};

    var procedure = "{ call RH_PROCESSAMENTO_SALARIAL_DB.PROCESSAR(?, ?, ?, ?, ?, ?, ?, ?, ?) }";

    try (var connection = dataSource.getConnection();
         var stmt = connection.prepareCall(procedure).unwrap(OracleCallableStatement.class);) {

      stmt.setString(1, startDate);
      stmt.setString(2, endDate);
      stmt.setPlsqlIndexTable(
          3,
          ccIds,
          ccIds.length,
          ccIds.length,
          OracleTypes.VARCHAR,
          32767
      );

      if (request.getRelacionamentoId() == null)
        stmt.setNull(4, Types.NUMERIC);
      else
        stmt.setLong(4, request.getRelacionamentoId());

      stmt.setString(5, request.getTipo());
      stmt.setString(6, applicationAuditorAware.getCurrentSubjectName());
      stmt.setInt(7, 0);
      stmt.registerOutParameter(8, Types.VARCHAR);
      stmt.setString(9, request.getObservacao());
      stmt.execute();

      return stmt.getString(8);

    } catch (SQLException ex) {
      throw new RuntimeException("Error executing PROCESSAR", ex);
    }
  }

  private void publicarNotificacoes(
      List<ProcessamentoSalarialEntity> processes,
      Function<ProcessamentoSalarialEntity, String> previousUserResolver,
      String action
  ) {
    var processesByUser = new LinkedHashMap<String, List<ProcessamentoSalarialEntity>>();

    for (var process : processes) {
      var previousUser = previousUserResolver.apply(process);
      if (StringUtils.hasText(previousUser)) {
        processesByUser.computeIfAbsent(previousUser, _ -> new ArrayList<>())
            .add(process);
      }
    }

    if (processesByUser.isEmpty()) {
      log.warn("No previous users found for salary processing notification: action={}", action);
      return;
    }

    var profilesByUser = iamUserProfileService.resolverPerfis(processesByUser.keySet());
    var notifications = new ArrayList<NotificationEvent>();

    processesByUser.forEach((userId, userProcesses) -> {
      var profile = profilesByUser.get(userId);
      if (profile == null || !StringUtils.hasText(profile.getEmail())) {
        log.warn("No email found for salary processing notification: user={} action={}", userId, action);
        return;
      }

      var recipientName = StringUtils.hasText(profile.getFullName())
          ? profile.getFullName()
          : profile.getUsername();
      var subject = "Processamento salarial - " + action;

      userProcesses.forEach(process -> {
        var body = "Olá %s,%n%nFoi executada a ação \"%s\" no processamento salarial %d."
            .formatted(recipientName, action, process.getId());

        notifications.add(NotificationEvent.text(profile.getEmail(), subject, body, process.getId(), null));
      });
    });

    if (notifications.isEmpty())
      return;

    notifications.forEach(notification -> {
      try {
        eventPublisher.publish(notification);
      } catch (RuntimeException exception) {
        log.error("Unable to publish salary processing notification to {}", notification.recipient(), exception);
      }
    });
  }

  private enum StatusProcessamento {
    VALIDADO,
    AUTORIZADO,
    PROCESSADO,
    ERRO_PROCESSAMENTO,
    VALIDADO_PROVISORIO,
    VALIDADO_DEFINITIVO,
    CABIMENTADO
  }
}
