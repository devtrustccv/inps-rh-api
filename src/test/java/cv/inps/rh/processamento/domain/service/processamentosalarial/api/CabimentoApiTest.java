package cv.inps.rh.processamento.domain.service.processamentosalarial.api;

import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CabimentoApiTest {

  private static final String BASE_URL = "http://wso2.test/services/SIPS_RH";

  private CabimentoApi api;
  private MockRestServiceServer server;

  @BeforeEach
  void setUp() {
    var restTemplate = new RestTemplate();
    server = MockRestServiceServer.bindTo(restTemplate).build();
    api = new CabimentoApi(restTemplate);
    ReflectionTestUtils.setField(api, "baseUrl", BASE_URL);
  }

  @Test
  void autorizaComOContratoDoServico() {
    responder("grh_cabimento_despesas_autorizar_api", """
        {"_postgrh_cabimento_despesas_autorizar_api":
          {"p_cab_id": "4494603", "p_utilizador": "100176", "p_sessid": "IP"}}
        """, """
        {"grh_cabimento_despesas_autorizar_element": {"grh_cabimento_despesas_autorizar_row": [
          {"o_status": "200", "o_message": "OK"}]}}
        """);

    assertThat(api.autorizar(4494603L, "100176").sucesso()).isTrue();
    server.verify();
  }

  @Test
  void estornaComSucessoQuandoOCodigoDeErroEZero() {
    responder("grh_cabimento_estorno_api", """
        {"_postgrh_cabimento_estorno_api": {"p_cab_id": "4494603", "p_motivo": "Cancelado"}}
        """, """
        {"grh_cabimento_estorno_element": {"grh_cabimento_estorno_row": [
          {"o_estorno": "1", "o_novo_cab_id": "2", "o_cod_erro": "0", "o_msg_erro": null}]}}
        """);

    assertThat(api.estornar(4494603L, "Cancelado").sucesso()).isTrue();
    server.verify();
  }

  @Test
  void devolveAMensagemQuandoOEstornoERecusado() {
    responder("grh_cabimento_estorno_api", "{}", """
        {"grh_cabimento_estorno_element": {"grh_cabimento_estorno_row": [
          {"o_estorno": null, "o_cod_erro": "-20436", "o_msg_erro": "reconciliado"}]}}
        """);

    var resultado = api.estornar(1L, "Cancelado");

    assertThat(resultado.sucesso()).isFalse();
    assertThat(resultado.mensagem()).isEqualTo("reconciliado");
  }

  @Test
  void consultaOEstadoDoPagamento() {
    responder("grh_cabimento_estado_api", """
        {"_postgrh_cabimento_estado_api": {"p_cab_id": "4494603"}}
        """, """
        {"grh_cabimento_estado_element": {"grh_cabimento_estado_row": [
          {"o_estado": "PAGO", "o_pago": "S", "o_valor_total": "1000,5", "o_valor_pago": "1000.5",
           "o_data_pagamento": "2026-12-04T14:30:00", "o_status": "200", "o_message": "Pago"}]}}
        """);

    var estado = api.consultarEstado(4494603L);

    assertThat(estado.pago()).isEqualTo("S");
    assertThat(estado.valorTotal()).isEqualByComparingTo("1000.5");
    assertThat(estado.valorPago()).isEqualByComparingTo("1000.5");
  }

  @Test
  void respondeBadGatewayQuandoNaoHaLinhaDeResposta() {
    responder("grh_cabimento_estado_api", "{}", "{\"Fault\": {\"faultcode\": \"x\"}}");

    assertBadGateway();
  }

  @Test
  void respondeBadGatewayQuandoOServicoFalha() {
    server.expect(requestTo(BASE_URL + "/grh_cabimento_estado_api")).andRespond(withServerError());

    assertBadGateway();
  }

  private void assertBadGateway() {
    assertThatThrownBy(() -> api.consultarEstado(1L))
        .isInstanceOfSatisfying(IgrpResponseStatusException.class,
            exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
  }

  private void responder(String servico, String pedido, String resposta) {
    server.expect(requestTo(BASE_URL + "/" + servico))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json(pedido))
        .andRespond(withSuccess(resposta, MediaType.APPLICATION_JSON));
  }
}
