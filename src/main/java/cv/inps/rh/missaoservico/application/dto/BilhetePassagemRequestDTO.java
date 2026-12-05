/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.missaoservico.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import cv.inps.rh.shared.application.dto.AnexoReqDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;


@Data
@NoArgsConstructor
@AllArgsConstructor


@IgrpDTO
public class BilhetePassagemRequestDTO  {

  private List<UUID> colaboradorIds;      // multiselect — funUuid OU uuid do colaborador da missão (o GET expõe ambos) — obrigatório
  private BigDecimal valor;               // obrigatório
  private AnexoReqDTO anexo;  // upload PDF — opcional
  // Spec 4.2: várias faturas por fornecedor. Quando vem (mesmo vazia) é a lista completa da
  // linha e substitui o "anexo"; null = usa o "anexo" (compatibilidade).
  private List<AnexoReqDTO> anexos;


}
