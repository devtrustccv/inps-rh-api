package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.Command;
import cv.inps.rh.processamento.application.dto.LicencaSemVencimentoEdicaoDTO;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EditarLicencaSemVencimentoCommand implements Command {

  private LicencaSemVencimentoEdicaoDTO licencasemvencimentoedicao;
  @NotBlank(message = "The field <licencaUuid> is required")
  private String licencaUuid;

}
