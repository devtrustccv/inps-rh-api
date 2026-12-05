package cv.inps.rh.assiduidade.application.queries;

import cv.igrp.framework.core.domain.Query;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


@Data
@NoArgsConstructor
@AllArgsConstructor
public class GetExportarMapaDgtQuery implements Query {

  /** Ilhas (id da geografia) a incluir; vazio = todas. */
  private List<Long> ilhaIds;

}
