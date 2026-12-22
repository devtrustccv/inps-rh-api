package cv.inps.rh.avaliacao.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Objectivo, KPI e meta de uma linha de objectivo comum, na edição da definição do ano. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@IgrpDTO
public class LinhaEdicaoComumDTO {

  /** uuid de RH_T_AVD_OBJECTIVO, tal como vem em {@code LinhaObjectivoComumDTO.id}. */
  @NotNull(message = "The field <id> is required")
  private UUID id;

  private String objectivo;
  private String kpi;
  private String meta;

}
