package cv.inps.rh.avaliacao.application.commands;

import cv.igrp.framework.core.domain.Command;
import cv.inps.rh.avaliacao.application.dto.RegistarAvaliacaoFinalDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RegistarAvaliacaoFinalCommand implements Command {


  private RegistarAvaliacaoFinalDTO registaravaliacaofinal;

}
