package cv.inps.rh.funcionario.application.service.eliminacao;

import cv.inps.rh.shared.application.constants.custom.Referencia;

import java.util.UUID;

/**
 * Registo do dossiê que pode ser eliminado por pedido de eliminação (validação {@code DELETE}).
 *
 * <p>Cada registo (substituição, rendimento, desconto, ...) cria o pedido no seu próprio serviço — é
 * lá que se sabe se ainda não foi processado — e implementa aqui o que acontece quando o validador
 * aprova. {@link EliminacaoValidacaoService} encontra a implementação pela {@link #referencia()}.</p>
 */
public interface EliminacaoRegisto {

  /** Referência da validação ({@code RH_T_VALIDACAO.REFERENCIA_NAME}) que esta implementação trata. */
  Referencia referencia();

  /**
   * Aplica a eliminação aprovada pelo validador. Volta a verificar que o registo pode ser eliminado
   * (pode ter sido processado entre o pedido e a aprovação) e lança 400 se já não puder.
   */
  void aplicarEliminacao(UUID referenciaUuid);
}
