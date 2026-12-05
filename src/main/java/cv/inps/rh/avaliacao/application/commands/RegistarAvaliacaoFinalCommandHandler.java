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
public class RegistarAvaliacaoFinalCommandHandler implements CommandHandler<RegistarAvaliacaoFinalCommand, ResponseEntity<SuccessResponseDTO>> {

  // Avaliação final directa dos colaboradores contratados (spec 2.1)

   private static final Logger LOGGER = LoggerFactory.getLogger(RegistarAvaliacaoFinalCommandHandler.class);

   private final AvaliacaoService avaliacaoService;

   public RegistarAvaliacaoFinalCommandHandler(AvaliacaoService avaliacaoService) {
      this.avaliacaoService = avaliacaoService;

   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(RegistarAvaliacaoFinalCommand command) {

      LOGGER.debug("RegistarAvaliacaoFinalCommand : {}", command);

      return avaliacaoService.registarAvaliacaoFinal(command);
   }

}
