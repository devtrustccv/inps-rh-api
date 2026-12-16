package cv.inps.rh.processamento.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.processamento.application.dto.EstadoCabimentoDTO;
import cv.inps.rh.processamento.domain.service.processamentosalarial.ProcessamentoSalarialReadService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class GetEstadoCabimentoQueryHandler implements QueryHandler<GetEstadoCabimentoQuery, ResponseEntity<EstadoCabimentoDTO>> {

  private final ProcessamentoSalarialReadService processamentoSalarialReadService;

  @IgrpQueryHandler
  public ResponseEntity<EstadoCabimentoDTO> handle(GetEstadoCabimentoQuery query) {
    return ResponseEntity.ok(processamentoSalarialReadService.getEstadoCabimento(query.getProcSalId()));
  }
}
