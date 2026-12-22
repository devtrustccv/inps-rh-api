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
public class EditarLicencaSemVencimentoCommandHandler implements CommandHandler<EditarLicencaSemVencimentoCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EditarLicencaSemVencimentoCommandHandler.class);

   private final LicencaSemVencimentoWriteService licencaService;

   public EditarLicencaSemVencimentoCommandHandler(LicencaSemVencimentoWriteService licencaService) {
     this.licencaService = licencaService;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(EditarLicencaSemVencimentoCommand command) {

      LOGGER.debug("EditarLicencaSemVencimentoCommand : {}", command);

      var dto = command.getLicencasemvencimentoedicao();
      return ResponseEntity.ok(licencaService.editar(IdentificadorUnico.from(command.getLicencaUuid()).valor(),
          dto != null ? dto.getDataInicio() : null, dto != null ? dto.getDataFim() : null,
          dto != null ? dto.getObservacao() : null));
   }

}
