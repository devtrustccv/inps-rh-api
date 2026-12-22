package cv.inps.rh.shared.domain.service.eliminacao;

import cv.inps.rh.shared.application.constants.custom.Referencia;

import java.util.UUID;

/**
 * Registo que se elimina por pedido de eliminação (validação DELETE). Cada implementação sabe
 * eliminar o seu registo — e os que dependem dele — quando o validador aprova o pedido.
 */
public interface EliminacaoPorValidacao {

  /** Referência das validações deste registo (RH_T_VALIDACAO.REFERENCIA_NAME). */
  Referencia referencia();

  /**
   * Elimina o registo depois de o pedido ser aprovado. Volta a verificar as regras: entre o pedido
   * e a decisão o registo pode ter sido apanhado pelo processamento salarial.
   */
  void aplicarEliminacao(UUID referenciaUuid);
}
