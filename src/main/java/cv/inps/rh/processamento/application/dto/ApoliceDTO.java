package cv.inps.rh.processamento.application.dto;

import cv.igrp.framework.stereotype.IgrpDTO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

/** Uma apólice do SOAT e as ilhas (zona) que cobre. Na BD é uma linha por ilha. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@IgrpDTO
public class ApoliceDTO {

  @NotBlank(message = "O número da apólice é obrigatório")
  @Size(max = 100, message = "O número da apólice não pode ter mais de 100 caracteres")
  private String numApolice;

  @NotNull(message = "A data de início da apólice é obrigatória")
  private LocalDate dataApolice;

  @NotEmpty(message = "Escolha pelo menos uma ilha para a apólice")
  private List<Long> ilhaIds;
}
