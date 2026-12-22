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
public class EliminarPagamentoCommandHandler implements CommandHandler<EliminarPagamentoCommand, ResponseEntity<SuccessResponseDTO>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(EliminarPagamentoCommandHandler.class);

   private final RemuneracaoEliminacaoService remuneracaoEliminacaoService;

   public EliminarPagamentoCommandHandler(RemuneracaoEliminacaoService remuneracaoEliminacaoService) {

     this.remuneracaoEliminacaoService = remuneracaoEliminacaoService;
   }

   @IgrpCommandHandler
   public ResponseEntity<SuccessResponseDTO> handle(EliminarPagamentoCommand command) {

      LOGGER.debug("EliminarPagamentoCommand : {}", command);

      return ResponseEntity.ok().body(
          remuneracaoEliminacaoService.eliminarDesconto(command.getIdFuncionario(), command.getPagamentoId()));
   }

}
