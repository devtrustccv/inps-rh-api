package cv.inps.rh.missaoservico.application.services;

import cv.inps.rh.missaoservico.application.constants.TipoProcesso;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.cabimento.CabimentoGateway;
import cv.inps.rh.shared.domain.service.cabimento.LinhaCabimento;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoLogisticaEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoProcessoEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.MissaoServicoEntity;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaDetEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoLogisticaEntityRepository;
import cv.inps.rh.shared.infrastructure.persistence.repository.MissaoProcessoEntityRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cabimento das linhas de logística da missão no financeiro (serviço WSO2, via {@link CabimentoGateway}).
 *
 * <p>Por agora só a Ajuda de Custo: o tipo de cabimento de Bilhete, Seguro e Alojamento e o centro
 * de custo que exigem ainda não foram definidos — esses processos seguem como até aqui (nº de
 * cabimento manual). Na Ajuda de Custo o beneficiário é o colaborador (pelo NIF) e o serviço escolhe
 * o centro de custo da direcção dele; a data fica com o valor por omissão do serviço.
 *
 * <p>A referência ({@code numero_mov}) é nossa — ver {@link #referencia}: a que o serviço gera
 * ({@code AJC-} + 8 caracteres do lote) repete-se em pedidos seguidos e dá ORA-00001
 * (UK_RH_API_CAB_PEDIDO). Cancelar a missão estorna os cabimentos que o serviço criou.
 *
 * <p>Uma linha cabimentada fica com o CAB_ID e ESTADO_CABIMENTO = CABIMENTADO (o estado no financeiro).
 * Ligado com {@code ENABLE_CABIMENTO_MISSAO=true}; desligado não chama o serviço.
 */
@Service
public class MissaoCabimentoService {

  private static final Logger LOGGER = LoggerFactory.getLogger(MissaoCabimentoService.class);
  static final String ESTADO_CABIMENTADO = "CABIMENTADO";
  static final String ESTADO_ANULADO = "ANULADO";
  private static final int MAX_MOTIVO_ESTORNO = 100;
  private static final DateTimeFormatter SUFIXO_REFERENCIA = DateTimeFormatter.ofPattern("ddHHmmss");
  private static final String ESTADO_ATIVO = "A";
  private static final int MAX_LINHAS_LOTE = 50;

  /** Tipo de cabimento do financeiro para cada processo da missão — só os já definidos. */
  private static final Map<TipoProcesso, String> TIPO_CABIMENTO = Map.of(TipoProcesso.AJUDA_CUSTO, "AJUDA_CUSTO");

  private final CabimentoGateway cabimentoGateway;
  private final MissaoLogisticaEntityRepository missaoLogisticaRepository;
  private final MissaoLogisticaDetEntityRepository missaoLogisticaDetRepository;
  private final MissaoProcessoEntityRepository missaoProcessoRepository;
  private final TransactionTemplate transactionTemplate;
  private final boolean ativo;

  public MissaoCabimentoService(CabimentoGateway cabimentoGateway,
                                MissaoLogisticaEntityRepository missaoLogisticaRepository,
                                MissaoLogisticaDetEntityRepository missaoLogisticaDetRepository,
                                MissaoProcessoEntityRepository missaoProcessoRepository,
                                TransactionTemplate transactionTemplate,
                                @Value("${missao.cabimentacao:false}") boolean ativo) {
    this.cabimentoGateway = cabimentoGateway;
    this.missaoLogisticaRepository = missaoLogisticaRepository;
    this.missaoLogisticaDetRepository = missaoLogisticaDetRepository;
    this.missaoProcessoRepository = missaoProcessoRepository;
    // Transacção NOVA: o automático corre no afterCommit da aprovação, em que a transacção dela já
    // terminou (com REQUIRED juntava-se a ela e o flush falhava com "no transaction is in progress").
    this.transactionTemplate = new TransactionTemplate(transactionTemplate.getTransactionManager());
    this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.ativo = ativo;
  }

  /** Se as linhas deste processo são cabimentadas pelo serviço (e o nº de cabimento não se escreve à mão). */
  public boolean cabimentaPeloServico(MissaoProcessoEntity processo) {
    return ativo && TIPO_CABIMENTO.containsKey(TipoProcesso.fromCodeOrThrow(processo.getTipoProcesso()));
  }

  /**
   * Cabimento automático do fim da Aprovação RH. Corre DEPOIS do commit da aprovação — assim um
   * rollback da aprovação não deixa cabimentos órfãos no financeiro — e uma recusa do serviço não
   * desfaz a aprovação: fica no log e a etapa Cabimento volta a tentar ao confirmar.
   */
  public void cabimentarAposAprovacao(MissaoProcessoEntity processo) {
    if (!cabimentaPeloServico(processo))
      return;
    var processoId = processo.getId();
    Runnable tarefa = () -> {
      try {
        transactionTemplate.executeWithoutResult(_ ->
            cabimentarPendentes(missaoProcessoRepository.findById(processoId).orElseThrow()));
      } catch (RuntimeException e) {
        LOGGER.warn("[MISSAO][CABIMENTO] Cabimento automático do processo {} não feito: {} — "
            + "fica para a etapa Cabimento.", processo.getUuid(), e.getMessage());
      }
    };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          tarefa.run();
        }
      });
    } else {
      tarefa.run();
    }
  }

  /**
   * Cabimenta as linhas activas do processo ainda sem cabimento, em lotes de até 50 (cada lote é
   * tudo ou nada no serviço). Uma recusa do serviço dá 400 com a mensagem dele.
   */
  public void cabimentarPendentes(MissaoProcessoEntity processo) {
    if (!cabimentaPeloServico(processo))
      return;
    var tipoCabimento = TIPO_CABIMENTO.get(TipoProcesso.fromCodeOrThrow(processo.getTipoProcesso()));
    var pendentes = missaoLogisticaRepository.findAllByMissaoProcessoId_IdOrderByIdAsc(processo.getId()).stream()
        .filter(l -> ESTADO_ATIVO.equals(l.getEstado()))
        .filter(l -> l.getCabId() == null && l.getEstadoCabimento() == null)
        .toList();
    if (pendentes.isEmpty())
      return;

    var nifs = nifPorLinha(pendentes);
    var missao = processo.getMissaoServId();
    var descritivo = "Ajuda de custo de Missão de serviço numero " + missao.getNrMissao()
        + (missao.getAno() != null ? "/" + missao.getAno() : "");

    for (int i = 0; i < pendentes.size(); i += MAX_LINHAS_LOTE) {
      var lote = pendentes.subList(i, Math.min(i + MAX_LINHAS_LOTE, pendentes.size()));
      var pedido = lote.stream()
          .map(l -> new LinhaCabimento(l.getValorTotal(), nifs.get(l.getId()), null, null, null, null,
              descritivo, referencia(missao, l), null, null))
          .toList();

      var resposta = cabimentoGateway.criar(tipoCabimento, pedido);
      // Logo à resposta, antes de gravar: se a gravação falhar, os cabimentos já existem no financeiro
      // e é por aqui que se encontram para estornar.
      LOGGER.info("[MISSAO][CABIMENTO] Processo {}: serviço respondeu {} \"{}\" lote {} — linhas {}",
          processo.getUuid(), resposta.status(), resposta.mensagem(), resposta.loteUuid(), resposta.linhas());
      if (!resposta.sucesso()) {
        throw IgrpResponseStatusException.badRequest(
            "O serviço financeiro recusou o cabimento (" + resposta.status() + "): " + resposta.mensagem());
      }
      for (var r : resposta.linhas()) {
        var linha = lote.get(r.linha() - 1);
        linha.setCabId(r.cabId());
        linha.setEstadoCabimento(ESTADO_CABIMENTADO);
      }
      // Gravar logo: o financeiro já tem estes cabimentos, mesmo que o lote seguinte seja recusado.
      missaoLogisticaRepository.saveAllAndFlush(lote);
    }
  }

  /**
   * Referência do cabimento ({@code numero_mov}, única por tipo no financeiro): nº da missão + linha
   * + dia/hora da tentativa, ex. {@code MIS43/26-319-15093245}. A tentativa entra porque o serviço
   * regista a referência mesmo quando recusa o pedido — repetir a mesma daria "Referencia ja utilizada".
   */
  static String referencia(MissaoServicoEntity missao, MissaoLogisticaEntity linha) {
    var ano = missao.getAno() != null ? "/" + (missao.getAno() % 100) : "";
    return "MIS" + missao.getNrMissao() + ano + "-" + linha.getId() + "-" + LocalDateTime.now().format(SUFIXO_REFERENCIA);
  }

  /**
   * Cancelamento da missão: estorna no financeiro os cabimentos que o serviço criou (linhas activas
   * com CAB_ID dos processos cabimentados pelo serviço) e marca-as ANULADO. Uma recusa do serviço
   * bloqueia o cancelamento (400) — senão o cabimento ficava cativo sem rasto; se o cabimento já
   * estiver anulado (tentativa anterior que não chegou a gravar), aceita-se.
   */
  public void estornarDaMissao(UUID missaoUuid, String motivo) {
    if (!ativo)
      return;
    var linhas = missaoLogisticaRepository.findAllByMissaoServId_Uuid(missaoUuid).stream()
        .filter(l -> ESTADO_ATIVO.equals(l.getEstado()))
        .filter(l -> l.getCabId() != null && !ESTADO_ANULADO.equals(l.getEstadoCabimento()))
        .filter(l -> l.getMissaoProcessoId() != null && cabimentaPeloServico(l.getMissaoProcessoId()))
        .toList();
    var motivoEstorno = motivo.length() > MAX_MOTIVO_ESTORNO ? motivo.substring(0, MAX_MOTIVO_ESTORNO) : motivo;
    for (var linha : linhas) {
      var resultado = cabimentoGateway.estornar(linha.getCabId(), motivoEstorno);
      if (!resultado.sucesso() && !ESTADO_ANULADO.equals(cabimentoGateway.consultarEstado(linha.getCabId()).estado())) {
        throw IgrpResponseStatusException.badRequest("Não foi possível anular o cabimento n.º " + linha.getCabId()
            + " no serviço financeiro: " + resultado.mensagem() + ". A missão não foi cancelada.");
      }
      linha.setEstadoCabimento(ESTADO_ANULADO);
      missaoLogisticaRepository.saveAndFlush(linha);
      LOGGER.info("[MISSAO][CABIMENTO] Cabimento {} anulado (cancelamento da missão {})", linha.getCabId(), missaoUuid);
    }
  }

  /** NIF do colaborador de cada linha (a Ajuda de Custo tem um colaborador por linha). */
  private Map<Long, String> nifPorLinha(List<MissaoLogisticaEntity> linhas) {
    var out = new HashMap<Long, String>();
    var semNif = new ArrayList<String>();
    var dets = missaoLogisticaDetRepository.findAllByMissaoLogistId_IdIn(linhas.stream().map(MissaoLogisticaEntity::getId).toList());
    for (var det : dets) {
      if (!ESTADO_ATIVO.equals(det.getEstado()))
        continue;
      var fun = det.getMissaoColabId().getFunId();
      if (fun == null || fun.getNif() == null) {
        semNif.add(fun != null && fun.getNome() != null ? fun.getNome() : "colaborador " + det.getMissaoColabId().getId());
      } else {
        out.put(det.getMissaoLogistId().getId(), fun.getNif().toString());
      }
    }
    if (!semNif.isEmpty())
      throw IgrpResponseStatusException.badRequest("Não é possível cabimentar: sem NIF no RH — " + String.join(", ", semNif));
    var semColab = linhas.stream().filter(l -> !out.containsKey(l.getId())).count();
    if (semColab > 0)
      throw IgrpResponseStatusException.badRequest("Não é possível cabimentar: " + semColab + " linha(s) sem colaborador");
    return out;
  }
}
