package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.processamento.domain.service.SoatService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;


@Component
public class CriarSoatCommandHandler implements CommandHandler<CriarSoatCommand, ResponseEntity<SuccessResponseDTO>> {

  private static final Logger LOGGER = LoggerFactory.getLogger(CriarSoatCommandHandler.class);

  private final SoatService soatService;

  public CriarSoatCommandHandler(SoatService soatService) {
    this.soatService = soatService;
  }

  @IgrpCommandHandler
  public ResponseEntity<SuccessResponseDTO> handle(CriarSoatCommand command) {

    LOGGER.debug("CriarSoatCommand : {}", command);

    return ResponseEntity.ok(soatService.criarSoat(command.getAno(), command.getMes()));
  }

}
