/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.configuracao.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@NoArgsConstructor
@AllArgsConstructor


@IgrpDTO
public class SituacaoLaboralMotivoRequestDTO  {


  private String associacaoId ;
  @NotBlank(message = "The field <motivo> is required")
  @jakarta.validation.constraints.Size(max = 200, message = "O motivo não pode ter mais de 200 caracteres.")

  private String motivo ;

}
