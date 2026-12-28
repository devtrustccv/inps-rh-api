package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.Command;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ValidarDetalheSoatCommand implements Command {

  @NotNull(message = "detalheId é obrigatório")
  private String detalheId;

  @NotNull(message = "decisao é obrigatório")
  private EstadoValidacao decisao;
}
