package cv.inps.rh.avaliacao.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** Nova nota da avaliação final directa (contratados). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@IgrpDTO
public class EditarAvaliacaoFinalDTO {

  @NotNull(message = "The field <avaliacaoFinal> is required")
  private BigDecimal avaliacaoFinal;

}
