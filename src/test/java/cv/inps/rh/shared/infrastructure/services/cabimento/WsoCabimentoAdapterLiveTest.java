package cv.inps.rh.shared.infrastructure.services.cabimento;

import cv.inps.rh.shared.domain.service.cabimento.LinhaCabimento;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Teste manual contra o serviço real: cria 1 cabimento, consulta-o e estorna-o. Só corre com
 * {@code -Dcabimento.live=<base url>} (ex.: http://3sbdev.inps.cv:8280/services/SIPS_RH) e
 * {@code -Dcabimento.nif=<NIF de um funcionário com conta bancária activa>}.
 */
@EnabledIfSystemProperty(named = "cabimento.live", matches = "http.+")
class WsoCabimentoAdapterLiveTest {

  @Test
  void criaConsultaEEstornaUmCabimento() {
    var api = new WsoCabimentoAdapter(new RestTemplate());
    ReflectionTestUtils.setField(api, "baseUrl", System.getProperty("cabimento.live"));

    var lote = api.criar("AJUDA_CUSTO", List.of(new LinhaCabimento(new BigDecimal("10"),
        System.getProperty("cabimento.nif"), null, null, null, null,
        "Teste integracao RH - cabimento a estornar", null, null, null)));
    System.out.println("CRIAR -> " + lote);
    assertThat(lote.sucesso()).as(lote.mensagem()).isTrue();

    var cabId = lote.linhas().getFirst().cabId();
    System.out.println("ESTADO -> " + api.consultarEstado(cabId));

    var estorno = api.estornar(cabId, "Teste de integracao RH - anular");
    System.out.println("ESTORNAR -> " + estorno);
    System.out.println("ESTADO DEPOIS -> " + api.consultarEstado(cabId));
    assertThat(estorno.sucesso()).as(estorno.mensagem()).isTrue();
  }
}
