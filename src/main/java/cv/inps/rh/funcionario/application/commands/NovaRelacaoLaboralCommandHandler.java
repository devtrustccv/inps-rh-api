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
public class NovaRelacaoLaboralCommandHandler implements CommandHandler<NovaRelacaoLaboralCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(NovaRelacaoLaboralCommandHandler.class);

   private final GestaoRelacaoLaboralService gestaoRelacaoLaboralService;
   public NovaRelacaoLaboralCommandHandler(GestaoRelacaoLaboralService gestaoRelacaoLaboralService) {
      this.gestaoRelacaoLaboralService = gestaoRelacaoLaboralService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(NovaRelacaoLaboralCommand command) {
      LOGGER.info("ValidarHistoricoLaboralCommandHandler.handle: {}", command);
      return ResponseEntity.ok(gestaoRelacaoLaboralService.registar(command));
   }

}
