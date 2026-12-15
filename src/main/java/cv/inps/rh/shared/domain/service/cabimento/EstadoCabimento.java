package cv.inps.rh.shared.domain.service.cabimento;

import java.math.BigDecimal;

/**
 * Situação de um cabimento no financeiro.
 *
 * @param estado        CABIMENTADO, AUTORIZADO, EM_PAGAMENTO, EMITIDO, PAGO_PARCIAL, PAGO, NEGADO, SEM_PAGAMENTO ou ANULADO
 * @param pago          S = pago, P = pago parcialmente, E = emitido, N = não pago
 * @param dataPagamento data da compensação, ou da emissão quando ainda só foi emitido
 */
public record EstadoCabimento(
    Long cabimentoId,
    String estado,
    String pago,
    BigDecimal valorTotal,
    BigDecimal valorPago,
    String dataPagamento,
    String mensagem
) {
}
