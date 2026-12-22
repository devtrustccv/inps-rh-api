package cv.inps.rh.funcionario.application.service.eliminacao;

import cv.inps.rh.shared.infrastructure.persistence.entity.ValidacaoEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Resposta dos "Eliminar" que as listas usam: diz se o registo saiu logo (P/C) ou se ficou um pedido
 * de eliminação para o validador decidir (registo já validado).
 */
public final class EliminacaoResposta {

  private EliminacaoResposta() {
  }

  public static Map<String, ?> de(boolean eliminadoLogo, UUID referenciaUuid, ValidacaoEntity pedido) {
    Map<String, Object> resp = new HashMap<>();
    resp.put("id", referenciaUuid != null ? referenciaUuid.toString() : null);
    resp.put("eliminado", eliminadoLogo);
    if (pedido != null && pedido.getUuid() != null)
      resp.put("validacaoId", pedido.getUuid().toString());
    resp.put("mensagem", eliminadoLogo
        ? "Registo eliminado."
        : "Pedido de eliminação enviado para validação.");
    return resp;
  }
}
