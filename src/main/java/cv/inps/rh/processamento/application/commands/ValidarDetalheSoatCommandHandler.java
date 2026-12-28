package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.processamento.domain.service.SoatService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ValidarDetalheSoatCommandHandler implements CommandHandler<ValidarDetalheSoatCommand, ResponseEntity<SuccessResponseDTO>> {

  private static final Logger LOGGER = LoggerFactory.getLogger(ValidarDetalheSoatCommandHandler.class);

  private final SoatService soatService;

  @IgrpCommandHandler
  public ResponseEntity<SuccessResponseDTO> handle(ValidarDetalheSoatCommand command) {

    LOGGER.debug("ValidarDetalheSoatCommand : {}", command);

    return ResponseEntity.ok(soatService.validarDetalhe(command.getDetalheId(), command.getDecisao()));
  }
}
