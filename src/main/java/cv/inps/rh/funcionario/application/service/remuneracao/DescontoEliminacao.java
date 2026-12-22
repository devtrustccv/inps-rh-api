package cv.inps.rh.funcionario.application.service.remuneracao;

import cv.inps.rh.funcionario.application.service.eliminacao.EliminacaoRegisto;
import cv.inps.rh.shared.application.constants.custom.Referencia;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Pedido de eliminação de desconto aprovado: ver {@link RemuneracaoEliminacaoService}. */
@Component
@RequiredArgsConstructor
public class DescontoEliminacao implements EliminacaoRegisto {

  private final RemuneracaoEliminacaoService remuneracaoEliminacaoService;

  @Override
  public Referencia referencia() {
    return Referencia.DESCONTO;
  }

  @Override
  public void aplicarEliminacao(UUID referenciaUuid) {
    remuneracaoEliminacaoService.aplicarEliminacaoDesconto(referenciaUuid);
  }
}
