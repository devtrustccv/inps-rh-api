package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.historicolaboral.GestaoRelacaoLaboralService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class ValidarRelacaoLaboralCommandHandler
      implements CommandHandler<ValidarRelacaoLaboralCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(ValidarRelacaoLaboralCommandHandler.class);

   private final GestaoRelacaoLaboralService gestaoRelacaoLaboralService;

   public ValidarRelacaoLaboralCommandHandler(GestaoRelacaoLaboralService gestaoRelacaoLaboralService) {
      this.gestaoRelacaoLaboralService = gestaoRelacaoLaboralService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(ValidarRelacaoLaboralCommand command) {

      LOGGER.debug("ValidarRelacaoLaboralCommand : {}", command);

      var data = gestaoRelacaoLaboralService.validar(command);
      return ResponseEntity.ok(data);
   }

}
