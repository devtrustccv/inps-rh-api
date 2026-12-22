package cv.inps.rh.assiduidade.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.assiduidade.application.services.HoraExtraServiceWrite;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class EliminarHoraExtraCommandHandler implements CommandHandler<EliminarHoraExtraCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarHoraExtraCommandHandler.class);

   private final HoraExtraServiceWrite horaExtraServiceWrite;
   public EliminarHoraExtraCommandHandler(HoraExtraServiceWrite horaExtraServiceWrite) {

     this.horaExtraServiceWrite = horaExtraServiceWrite;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(EliminarHoraExtraCommand command) {

      LOGGER.debug("EliminarHoraExtraCommand : {}", command);


      return ResponseEntity.ok(horaExtraServiceWrite.eliminarHoraExtra(command));
   }

}
