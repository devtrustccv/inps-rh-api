package cv.inps.rh.avaliacao.application.commands;

import cv.igrp.framework.core.domain.Command;
import cv.inps.rh.avaliacao.application.dto.EdicaoObjectivosComunsDTO;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EditarObjectivosComunsCommand implements Command {

  private EdicaoObjectivosComunsDTO edicaoobjectivoscomuns;
  @NotNull(message = "The field <ano> is required")
  private Integer ano;

}
