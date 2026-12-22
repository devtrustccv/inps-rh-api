package cv.inps.rh.funcionario.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.funcionario.application.service.remuneracao.RemuneracaoEliminacaoService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class EliminarRemuneracaoCommandHandler implements CommandHandler<EliminarRemuneracaoCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarRemuneracaoCommandHandler.class);

   private final RemuneracaoEliminacaoService remuneracaoEliminacaoService;

   public EliminarRemuneracaoCommandHandler(RemuneracaoEliminacaoService remuneracaoEliminacaoService) {

     this.remuneracaoEliminacaoService = remuneracaoEliminacaoService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EliminarRemuneracaoCommand command) {

      LOGGER.debug("EliminarRemuneracaoCommand : {}", command);

      return ResponseEntity.ok().body(
          remuneracaoEliminacaoService.eliminarRendimento(command.getIdFuncionario(), command.getRemuneracaoId()));
   }

}
