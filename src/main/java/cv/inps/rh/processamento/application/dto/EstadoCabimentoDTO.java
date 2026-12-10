package cv.inps.rh.processamento.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@IgrpDTO
public record EstadoCabimentoDTO(
    Long cabimentoId,

    @Schema(description = "CABIMENTADO, AUTORIZADO, EM_PAGAMENTO, EMITIDO, PAGO_PARCIAL, PAGO, NEGADO, SEM_PAGAMENTO ou ANULADO")
    String estado,

    @Schema(description = "S = pago, P = pago parcialmente, E = emitido, N = não pago")
    String pago,

    BigDecimal valorTotal,
    BigDecimal valorPago,

    @Schema(description = "Data da compensação, ou da emissão quando ainda só foi emitido (yyyy-MM-dd'T'HH:mm:ss)")
    String dataPagamento,

    String mensagem
) {
}
