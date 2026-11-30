package cv.inps.rh.emprestimo.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.emprestimo.application.dto.PlanoFinanceiroRowDTO;
import cv.inps.rh.emprestimo.domain.service.EmprestimoReadService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GetSimulacaoRenegociacaoQueryHandler implements QueryHandler<GetSimulacaoRenegociacaoQuery, ResponseEntity<List<PlanoFinanceiroRowDTO>>> {

  private static final Logger LOGGER = LoggerFactory.getLogger(GetSimulacaoRenegociacaoQueryHandler.class);

  private final EmprestimoReadService emprestimoReadService;

  public GetSimulacaoRenegociacaoQueryHandler(EmprestimoReadService emprestimoReadService) {
    this.emprestimoReadService = emprestimoReadService;
  }

  @IgrpQueryHandler
  public ResponseEntity<List<PlanoFinanceiroRowDTO>> handle(GetSimulacaoRenegociacaoQuery query) {

    LOGGER.debug("GetSimulacaoRenegociacaoQuery: {}", query);

    return ResponseEntity.ok(emprestimoReadService.simularRenegociacao(
        query.getEmprestimoId(), query.getTipoSituacao(), query.getValorReforco(), query.getNumeroPrestacao()));
  }

}
