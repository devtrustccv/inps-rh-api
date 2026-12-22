package cv.inps.rh.assiduidade.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.assiduidade.application.dto.EliminacaoPendenteDTO;
import cv.inps.rh.shared.domain.service.eliminacao.PedidoEliminacaoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GetEliminacoesPendentesQueryHandler implements QueryHandler<GetEliminacoesPendentesQuery, ResponseEntity<List<EliminacaoPendenteDTO>>>{

  private static final Logger LOGGER = LoggerFactory.getLogger(GetEliminacoesPendentesQueryHandler.class);

  private final PedidoEliminacaoService pedidoEliminacaoService;

  public GetEliminacoesPendentesQueryHandler(PedidoEliminacaoService pedidoEliminacaoService) {

    this.pedidoEliminacaoService = pedidoEliminacaoService;
  }

   @IgrpQueryHandler
  public ResponseEntity<List<EliminacaoPendenteDTO>> handle(GetEliminacoesPendentesQuery query) {

    LOGGER.debug("GetEliminacoesPendentesQuery: {}", query);


    return ResponseEntity.ok(pedidoEliminacaoService.pendentes(query.getReferencia()).stream()
        .map(p -> new EliminacaoPendenteDTO(p.get("referenciaUuid"), p.get("validacaoId")))
        .toList());
  }

}
