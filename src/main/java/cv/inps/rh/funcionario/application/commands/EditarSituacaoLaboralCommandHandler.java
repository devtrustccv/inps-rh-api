package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.historicolaboral.HistoricoLaboralWriteService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class EditarSituacaoLaboralCommandHandler
      implements CommandHandler<EditarSituacaoLaboralCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EditarSituacaoLaboralCommandHandler.class);

   private final HistoricoLaboralWriteService historicoLaboralWriteService;

   public EditarSituacaoLaboralCommandHandler(HistoricoLaboralWriteService historicoLaboralWriteService) {
      this.historicoLaboralWriteService = historicoLaboralWriteService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EditarSituacaoLaboralCommand command) {

      LOGGER.debug("EditarSituacaoLaboralCommand : {}", command);

      var data = historicoLaboralWriteService.editarSituacao(command);
      return ResponseEntity.ok(data);
   }

}
