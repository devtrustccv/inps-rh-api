package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class ValidarEliminacaoCommandHandler implements CommandHandler<ValidarEliminacaoCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(ValidarEliminacaoCommandHandler.class);

   private final EliminacaoValidacaoService eliminacaoValidacaoService;

   public ValidarEliminacaoCommandHandler(EliminacaoValidacaoService eliminacaoValidacaoService) {

     this.eliminacaoValidacaoService = eliminacaoValidacaoService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(ValidarEliminacaoCommand command) {

      LOGGER.debug("ValidarEliminacaoCommand : {}", command);

      var dto = command.getValidareliminacaorequest();
      return ResponseEntity.ok().body(eliminacaoValidacaoService.validar(command.getIdValidacao(),
          dto != null ? dto.getValidar() : null, dto != null ? dto.getObs() : null));
   }

}
