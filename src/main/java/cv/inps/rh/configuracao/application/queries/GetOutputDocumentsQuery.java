package cv.inps.rh.configuracao.application.queries;

import cv.igrp.framework.core.domain.Query;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@NoArgsConstructor
@AllArgsConstructor
public class GetOutputDocumentsQuery implements Query {

  @NotBlank(message = "The field <tipoDocumento> is required")
  private String tipoDocumento;
  @NotBlank(message = "The field <pageNumber> is required")
  private String pageNumber;
  @NotBlank(message = "The field <pageSize> is required")
  private String pageSize;
  @NotBlank(message = "The field <titulo> is required")
  private String titulo;
  @NotBlank(message = "The field <assinadoPor> is required")
  private String assinadoPor;
  @NotBlank(message = "The field <estado> is required")
  private String estado;

}
