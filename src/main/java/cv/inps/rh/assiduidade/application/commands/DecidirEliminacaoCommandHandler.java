package cv.inps.rh.assiduidade.application.commands;

import cv.igrp.framework.core.domain.CommandHandler;
import cv.igrp.framework.stereotype.IgrpCommandHandler;
import cv.inps.rh.shared.domain.service.eliminacao.PedidoEliminacaoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class DecidirEliminacaoCommandHandler implements CommandHandler<DecidirEliminacaoCommand, ResponseEntity<Map<String, ?>>> {

   private static final Logger LOGGER = LoggerFactory.getLogger(DecidirEliminacaoCommandHandler.class);

   private final PedidoEliminacaoService pedidoEliminacaoService;
   public DecidirEliminacaoCommandHandler(PedidoEliminacaoService pedidoEliminacaoService) {

     this.pedidoEliminacaoService = pedidoEliminacaoService;
   }

   @IgrpCommandHandler
   public ResponseEntity<Map<String, ?>> handle(DecidirEliminacaoCommand command) {

      LOGGER.debug("DecidirEliminacaoCommand : {}", command);


      return ResponseEntity.ok(pedidoEliminacaoService.decidir(command.getValidacaoId(),
          command.getDecisaoeliminacao() != null ? command.getDecisaoeliminacao().getValidar() : null,
          command.getDecisaoeliminacao() != null ? command.getDecisaoeliminacao().getObs() : null));
   }

}
