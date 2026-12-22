package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.ValidarContratoService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class EliminarContratoCommandHandler implements CommandHandler<EliminarContratoCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarContratoCommandHandler.class);

   private final ValidarContratoService validarContratoService;

   public EliminarContratoCommandHandler(ValidarContratoService validarContratoService) {

     this.validarContratoService = validarContratoService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EliminarContratoCommand command) {

      LOGGER.debug("EliminarContratoCommand : {}", command);

      return ResponseEntity.ok().body(
          validarContratoService.eliminar(command.getIdFuncionario(), command.getContratoId()));
   }

}
