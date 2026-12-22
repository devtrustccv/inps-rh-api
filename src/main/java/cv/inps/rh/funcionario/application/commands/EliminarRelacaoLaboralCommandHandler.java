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
public class EliminarRelacaoLaboralCommandHandler implements CommandHandler<EliminarRelacaoLaboralCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarRelacaoLaboralCommandHandler.class);

   private final GestaoRelacaoLaboralService gestaoRelacaoLaboralService;

   public EliminarRelacaoLaboralCommandHandler(GestaoRelacaoLaboralService gestaoRelacaoLaboralService) {

     this.gestaoRelacaoLaboralService = gestaoRelacaoLaboralService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EliminarRelacaoLaboralCommand command) {

      LOGGER.debug("EliminarRelacaoLaboralCommand : {}", command);

      return ResponseEntity.ok().body(
          gestaoRelacaoLaboralService.eliminar(command.getIdFuncionario(), command.getTiprelUuid()));
   }

}
