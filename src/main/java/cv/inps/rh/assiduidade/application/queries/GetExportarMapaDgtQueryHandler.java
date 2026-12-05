package cv.inps.rh.assiduidade.application.queries;

import cv.igrp.framework.core.domain.QueryHandler;
import cv.igrp.framework.stereotype.IgrpQueryHandler;
import cv.inps.rh.assiduidade.application.services.MapaDgtExcelExportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;


@Component
public class GetExportarMapaDgtQueryHandler
    implements QueryHandler<GetExportarMapaDgtQuery, ResponseEntity<byte[]>> {

  private static final Logger LOGGER = LoggerFactory.getLogger(GetExportarMapaDgtQueryHandler.class);
  private static final MediaType EXCEL_TYPE =
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

  private final MapaDgtExcelExportService mapaDgtExcelExportService;

  public GetExportarMapaDgtQueryHandler(MapaDgtExcelExportService mapaDgtExcelExportService) {
    this.mapaDgtExcelExportService = mapaDgtExcelExportService;
  }

  @IgrpQueryHandler
  public ResponseEntity<byte[]> handle(GetExportarMapaDgtQuery query) {

    LOGGER.debug("GetExportarMapaDgtQuery: {}", query);

    byte[] excel = mapaDgtExcelExportService.exportar(query.getIlhaIds());

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(EXCEL_TYPE);
    headers.setContentDisposition(
        ContentDisposition.attachment().filename("mapa-dgt.xlsx").build());
    headers.setContentLength(excel.length);

    return ResponseEntity.ok().headers(headers).body(excel);
  }

}
