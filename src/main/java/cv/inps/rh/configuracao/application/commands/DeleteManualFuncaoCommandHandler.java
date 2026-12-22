package cv.inps.rh.configuracao.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.configuracao.application.services.ManualFuncaoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class DeleteManualFuncaoCommandHandler implements CommandHandler<DeleteManualFuncaoCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(DeleteManualFuncaoCommandHandler.class);

   private final ManualFuncaoService manualFuncaoService;

   public DeleteManualFuncaoCommandHandler(ManualFuncaoService manualFuncaoService) {
      this.manualFuncaoService = manualFuncaoService;

   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(DeleteManualFuncaoCommand command) {

      LOGGER.debug("DeleteManualFuncaoCommand : {}", command);

      return manualFuncaoService.eliminar(command.getId());
   }

}
