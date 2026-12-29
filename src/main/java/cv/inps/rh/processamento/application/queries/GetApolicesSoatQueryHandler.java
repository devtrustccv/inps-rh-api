package cv.inps.rh.processamento.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.processamento.domain.service.SoatService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
public class GetApolicesSoatQueryHandler implements QueryHandler<GetApolicesSoatQuery, ResponseEntity<WrapperListDTO>> {

  private static final Logger LOGGER = LoggerFactory.getLogger(GetApolicesSoatQueryHandler.class);

  private final SoatService service;

  public GetApolicesSoatQueryHandler(SoatService service) {
    this.service = service;
  }

  @IgrpQueryHandler
  public ResponseEntity<WrapperListDTO> handle(GetApolicesSoatQuery query) {

    LOGGER.debug("Getting active insurance policy data");

    var data = service.getApolices(
        query.getPage(),
        query.getSize()
    );

    return ResponseEntity.ok(data);
  }
}
