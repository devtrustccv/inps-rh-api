package cv.inps.rh.processamento.domain.service;

import cv.inps.rh.shared.application.detalhe.Campos;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatDetalheEntity;
import cv.inps.rh.shared.infrastructure.persistence.entity.SoatDetalheEntity_;
import org.springframework.data.util.Lazy;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** Campos do detalhe do SOAT que vão a validação (Lazy: o metamodel só existe depois do arranque). */
@Component
public class SoatDetalheCampos implements Supplier<Campos<SoatDetalheEntity>> {

  static final String DIAS = "nuTrabMan";
  static final String REMUNERACAO = "vlRemunMan";

  private final Lazy<Campos<SoatDetalheEntity>> campos = Lazy.of(() ->
      Campos.de(SoatDetalheEntity.class)
          .campo(SoatDetalheEntity_.nuTrabMan, "Dias de trabalho")
          .montante(SoatDetalheEntity_.vlRemunMan, "Remuneração"));

  @Override
  public Campos<SoatDetalheEntity> get() {
    return campos.get();
  }
}
