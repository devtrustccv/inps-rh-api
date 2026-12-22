package cv.inps.rh.assiduidade.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.assiduidade.application.dto.EliminacaoPendenteDTO;
import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoValidacaoService;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GetEliminacoesPendentesQueryHandler implements QueryHandler<GetEliminacoesPendentesQuery, ResponseEntity<List<EliminacaoPendenteDTO>>>{

  private static final Logger LOGGER = LoggerFactory.getLogger(GetEliminacoesPendentesQueryHandler.class);

  private final EliminacaoValidacaoService eliminacaoValidacaoService;

  public GetEliminacoesPendentesQueryHandler(EliminacaoValidacaoService eliminacaoValidacaoService) {

    this.eliminacaoValidacaoService = eliminacaoValidacaoService;
  }

   @IgrpQueryHandler
  public ResponseEntity<List<EliminacaoPendenteDTO>> handle(GetEliminacoesPendentesQuery query) {

    LOGGER.debug("GetEliminacoesPendentesQuery: {}", query);


    var referencia = Referencia.fromString(query.getReferencia())
        .orElseThrow(() -> IgrpResponseStatusException.badRequest("Referência inválida: " + query.getReferencia()));
    return ResponseEntity.ok(eliminacaoValidacaoService.pendentes(referencia).stream()
        .filter(v -> v.getReferenciaUuid() != null && v.getUuid() != null)
        .map(v -> new EliminacaoPendenteDTO(v.getReferenciaUuid().toString(), v.getUuid().toString()))
        .toList());
  }

}
