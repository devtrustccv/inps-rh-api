package cv.inps.rh.shared.domain.service.cabimento;

import java.util.List;

/**
 * Resposta do pedido de criação.
 *
 * @param status   código do serviço: 200 = lote criado; 400/403/404/409/422 = recusado; 500 = erro do serviço
 * @param loteUuid identificador do lote no financeiro, para rastreio (vem mesmo quando é recusado)
 * @param linhas   resultado de cada linha, pela ordem do pedido (vazio quando o lote é recusado antes das linhas)
 */
public record LoteCabimento(String status, String mensagem, String loteUuid, List<Linha> linhas) {

  public boolean sucesso() {
    return "200".equals(status);
  }

  /**
   * @param linha  posição da linha no pedido, a partir de 1
   * @param cabId  número do cabimento criado
   * @param estado S = criado, E = erro
   */
  public record Linha(int linha, Long cabId, String referencia, Long ccId, String estado, String mensagem) {
  }
}
