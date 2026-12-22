package cv.inps.rh.funcionario.application.service.remuneracao;

import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Pedido de eliminação de rendimento aprovado: ver {@link RemuneracaoEliminacaoService}. */
@Component
@RequiredArgsConstructor
public class RendimentoEliminacao implements EliminacaoRegisto {

  private final RemuneracaoEliminacaoService remuneracaoEliminacaoService;

  @Override
  public Referencia referencia() {
    return Referencia.RENDIMENTO;
  }

  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    remuneracaoEliminacaoService.aplicarEliminacaoRendimento(referenciaUuid);
  }
}
