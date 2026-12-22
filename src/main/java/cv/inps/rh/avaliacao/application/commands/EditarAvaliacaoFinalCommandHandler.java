package cv.inps.rh.avaliacao.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.avaliacao.application.services.AvaliacaoService;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;


@Component
public class EditarAvaliacaoFinalCommandHandler implements CommandHandler<EditarAvaliacaoFinalCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EditarAvaliacaoFinalCommandHandler.class);

   private final AvaliacaoService avaliacaoService;

   public EditarAvaliacaoFinalCommandHandler(AvaliacaoService avaliacaoService) {
      this.avaliacaoService = avaliacaoService;

   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EditarAvaliacaoFinalCommand command) {

      LOGGER.debug("EditarAvaliacaoFinalCommand : {}", command);

      return avaliacaoService.editarAvaliacaoFinal(command.getUuid(), command.getEditaravaliacaofinal());
   }

}
