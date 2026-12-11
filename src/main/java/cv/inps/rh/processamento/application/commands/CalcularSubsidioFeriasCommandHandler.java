package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.processamento.domain.service.SubsidioService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;


@Slf4j
@Component
public class CalcularSubsidioFeriasCommandHandler implements CommandHandler<CalcularSubsidioFeriasCommand, ResponseEntity<String>> {

  private final SubsidioService subsidioService;

  public CalcularSubsidioFeriasCommandHandler(SubsidioService subsidioService) {
    this.subsidioService = subsidioService;
  }

  @IgrpCommandHandler
  public ResponseEntity<String> handle(CalcularSubsidioFeriasCommand command) {

    log.debug("CalcularSubsidioFeriasCommand : {}", command);

    subsidioService.calcularSubsidioferias(command.getAno());

    return ResponseEntity.ok().build();
  }

}
