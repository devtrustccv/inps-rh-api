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
public class EliminarDefinicaoObjetivoCommandHandler implements CommandHandler<EliminarDefinicaoObjetivoCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarDefinicaoObjetivoCommandHandler.class);

   private final AvaliacaoService avaliacaoService;

   public EliminarDefinicaoObjetivoCommandHandler(AvaliacaoService avaliacaoService) {
      this.avaliacaoService = avaliacaoService;

   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EliminarDefinicaoObjetivoCommand command) {

      LOGGER.debug("EliminarDefinicaoObjetivoCommand : {}", command);

      return avaliacaoService.eliminarDefinicaoObjetivo(command.getUuid());
   }

}
