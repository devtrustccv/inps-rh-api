package cv.inps.rh.assiduidade.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.assiduidade.application.services.FeriaWriteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class EliminarPedidoFeriaCommandHandler implements CommandHandler<EliminarPedidoFeriaCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarPedidoFeriaCommandHandler.class);

   private final FeriaWriteService feriaWriteService;
   public EliminarPedidoFeriaCommandHandler(FeriaWriteService feriaWriteService) {

     this.feriaWriteService = feriaWriteService;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(EliminarPedidoFeriaCommand command) {

      LOGGER.debug("EliminarPedidoFeriaCommand : {}", command);


      return ResponseEntity.ok(feriaWriteService.eliminarPedidoFeria(command));
   }

}
