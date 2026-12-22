package cv.inps.rh.processamento.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.LicencaSemVencimentoWriteService;
import cv.inps.rh.shared.domain.models.IdentificadorUnico;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class EliminarLicencaSemVencimentoCommandHandler implements CommandHandler<EliminarLicencaSemVencimentoCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarLicencaSemVencimentoCommandHandler.class);

   private final LicencaSemVencimentoWriteService licencaService;

   public EliminarLicencaSemVencimentoCommandHandler(LicencaSemVencimentoWriteService licencaService) {
     this.licencaService = licencaService;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(EliminarLicencaSemVencimentoCommand command) {

      LOGGER.debug("EliminarLicencaSemVencimentoCommand : {}", command);

      return ResponseEntity.ok(licencaService.eliminar(IdentificadorUnico.from(command.getLicencaUuid()).valor()));
   }

}
