/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.funcionario.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor


@IgrpDTO
public class RelacaoLaboralReqDTO  {


  private Long situacaoLaboral ;


  private String motivo ;


  private LocalDate dataInicioSituacao ;


  private LocalDate dataFimSituacao ;


  private String observacao ;


  private String tipoOrdemServico ;


  private String tipoRelacaoLaboral ;


  private Integer situacaoAtual ;


  private Integer temCarreira ;


  private Long direcao ;


  private Long secao ;


  private Long localTrabalho ;


  private Long carreira ;


  private Long escalao ;


  private Long cargo ;


  private BigDecimal salario ;


  private String moeda ;


  private LocalDate dataInicio ;


  private LocalDate dataFim ;


  private EstadoValidacao validar ;

}
