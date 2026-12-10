/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.avaliacao.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor


@IgrpDTO
public class RegistarAvaliacaoFinalDTO  {

  @NotNull(message = "The field <funUuid> is required")
  private UUID funUuid ;
  @NotNull(message = "The field <avaliacaoFinal> is required")
  private BigDecimal avaliacaoFinal ;

  private Integer ano ;

}
