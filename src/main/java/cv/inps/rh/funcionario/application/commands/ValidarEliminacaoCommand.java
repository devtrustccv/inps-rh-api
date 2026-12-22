package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.Command;
import cv.inps.rh.funcionario.application.dto.ValidarEliminacaoRequestDTO;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ValidarEliminacaoCommand implements Command {


  private ValidarEliminacaoRequestDTO validareliminacaorequest;
  @NotBlank(message = "The field <idValidacao> is required")
  private String idValidacao;

}
