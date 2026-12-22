package cv.inps.rh.processamento.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Editar Licença S/Vencimento: sem processamento editam-se as datas e a observação; com
 * processamento só a Data Fim (o resto é ignorado). Datas em dd-MM-yyyy ou yyyy-MM-dd.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@IgrpDTO
public class LicencaSemVencimentoEdicaoDTO {

  private String dataInicio;
  private String dataFim;
  private String observacao;

}
