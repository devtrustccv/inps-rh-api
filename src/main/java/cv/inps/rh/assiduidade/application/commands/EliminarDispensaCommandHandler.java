package cv.inps.rh.assiduidade.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.assiduidade.application.services.DispensaWriteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class EliminarDispensaCommandHandler implements CommandHandler<EliminarDispensaCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarDispensaCommandHandler.class);

   private final DispensaWriteService dispensaWriteService;
   public EliminarDispensaCommandHandler(DispensaWriteService dispensaWriteService) {

     this.dispensaWriteService = dispensaWriteService;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(EliminarDispensaCommand command) {

      LOGGER.debug("EliminarDispensaCommand : {}", command);


      return ResponseEntity.ok(dispensaWriteService.eliminarDispensa(command));
   }

}
