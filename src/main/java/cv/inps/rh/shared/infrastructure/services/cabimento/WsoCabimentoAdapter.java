package cv.inps.rh.shared.infrastructure.services.cabimento;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import cv.inps.rh.shared.domain.exceptions.IgrpResponseStatusException;
import cv.inps.rh.shared.domain.service.cabimento.CabimentoGateway;
import cv.inps.rh.shared.domain.service.cabimento.EstadoCabimento;
import cv.inps.rh.shared.domain.service.cabimento.LinhaCabimento;
import cv.inps.rh.shared.domain.service.cabimento.LoteCabimento;
import cv.inps.rh.shared.domain.service.cabimento.ResultadoCabimento;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adapter dos serviços de cabimento do Data Service SIPS_RH (WSO2) — ver o "Guia de Utilização dos
 * Serviços de Cabimento". Todos os parâmetros seguem como texto; a resposta vem em
 * {@code <servico>_element.<servico>_row}.
 */
@Slf4j
@Component
public class WsoCabimentoAdapter implements CabimentoGateway {

  private static final String SUCESSO = "200";
  private static final String SUCESSO_ESTORNO = "0";
  private static final int MAX_LINHAS = 50;
  private static final DateTimeFormatter DATA_MOV = DateTimeFormatter.ofPattern("dd-MM-yyyy");

  /**
   * O {@code o_resultado} é gerado pelo Oracle e traz números como {@code 1000.} (ponto sem casas
   * decimais), que o JSON estrito não aceita.
   */
  private static final ObjectMapper JSON = JsonMapper.builder()
      .enable(JsonReadFeature.ALLOW_TRAILING_DECIMAL_POINT_FOR_NUMBERS)
      .build();

  private final RestTemplate restTemplate;

  @Value("${cabimento.base.url}")
  private String baseUrl;

  public WsoCabimentoAdapter(RestTemplate restTemplate) {
    this.restTemplate = restTemplate;
  }

  @Override
  public LoteCabimento criar(String tipoCodigo, List<LinhaCabimento> linhas) {
    if (!StringUtils.hasText(tipoCodigo))
      throw new IllegalArgumentException("O tipo de cabimento é obrigatório");
    if (linhas == null || linhas.isEmpty() || linhas.size() > MAX_LINHAS)
      throw new IllegalArgumentException("O lote de cabimento deve ter entre 1 e " + MAX_LINHAS + " linhas");

    var linha = chamar("grh_cabimento_despesas", Map.of(
        "p_tipo_codigo", tipoCodigo,
        "p_linhas", serializar(linhas)
    ));
    return new LoteCabimento(
        texto(linha, "o_status"),
        texto(linha, "o_message"),
        texto(linha, "o_lote_uuid"),
        linhasDoResultado(texto(linha, "o_resultado"))
    );
  }

  @Override
  public ResultadoCabimento autorizar(Long cabId, String utilizadorSigof) {
    var linha = chamar("grh_cabimento_despesas_autorizar", Map.of(
        "p_cab_id", cabId.toString(),
        "p_utilizador", utilizadorSigof,
        "p_sessid", "IP"
    ));
    return new ResultadoCabimento(SUCESSO.equals(texto(linha, "o_status")), texto(linha, "o_message"));
  }

  @Override
  public ResultadoCabimento estornar(Long cabId, String motivo) {
    var linha = chamar("grh_cabimento_estorno", Map.of(
        "p_cab_id", cabId.toString(),
        "p_motivo", motivo
    ));
    return new ResultadoCabimento(SUCESSO_ESTORNO.equals(texto(linha, "o_cod_erro")), texto(linha, "o_msg_erro"));
  }

  @Override
  public EstadoCabimento consultarEstado(Long cabId) {
    var linha = chamar("grh_cabimento_estado", Map.of("p_cab_id", cabId.toString()));
    var mensagem = texto(linha, "o_message");
    if (!SUCESSO.equals(texto(linha, "o_status")))
      throw IgrpResponseStatusException.badRequest(
          "O serviço financeiro recusou a consulta do cabimento %d: %s".formatted(cabId, mensagem));

    return new EstadoCabimento(
        cabId,
        texto(linha, "o_estado"),
        texto(linha, "o_pago"),
        valor(linha, "o_valor_total"),
        valor(linha, "o_valor_pago"),
        texto(linha, "o_data_pagamento"),
        mensagem
    );
  }

  /** {@code p_linhas} vai como texto: o array JSON serializado, só com os campos preenchidos. */
  private static String serializar(List<LinhaCabimento> linhas) {
    var array = new ArrayList<Map<String, Object>>();
    for (var l : linhas) {
      var m = new LinkedHashMap<String, Object>();
      m.put("montante", l.montante());
      colocar(m, "nif", l.nif());
      colocar(m, "nib", l.nib());
      colocar(m, "ent_id", l.entId());
      colocar(m, "cc_id", l.ccId());
      colocar(m, "data_mov", l.dataMov() != null ? DATA_MOV.format(l.dataMov()) : null);
      colocar(m, "descritivo", l.descritivo());
      colocar(m, "numero_mov", l.numeroMov());
      colocar(m, "tipo_mov", l.tipoMov());
      colocar(m, "financo", l.financo());
      array.add(m);
    }
    try {
      return JSON.writeValueAsString(array);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Não foi possível serializar as linhas do cabimento", e);
    }
  }

  private static void colocar(Map<String, Object> m, String campo, Object valor) {
    if (valor instanceof String s ? StringUtils.hasText(s) : valor != null)
      m.put(campo, valor);
  }

  private static List<LoteCabimento.Linha> linhasDoResultado(String resultado) {
    if (!StringUtils.hasText(resultado))
      return List.of();
    JsonNode raiz;
    try {
      raiz = JSON.readTree(resultado);
    } catch (JsonProcessingException e) {
      log.error("o_resultado do cabimento não é JSON válido: {}", resultado, e);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY, "O serviço financeiro de cabimentos devolveu uma resposta inesperada");
    }
    var out = new ArrayList<LoteCabimento.Linha>();
    for (var n : raiz.path("linhas")) {
      out.add(new LoteCabimento.Linha(
          n.path("linha").asInt(),
          numero(n, "cab_id"),
          texto(n, "referencia"),
          numero(n, "cc_id"),
          texto(n, "estado"),
          texto(n, "mensagem")
      ));
    }
    return out;
  }

  private JsonNode chamar(String servico, Map<String, String> parametros) {
    if (!StringUtils.hasText(baseUrl))
      throw IgrpResponseStatusException.serviceUnavailable("O endereço dos serviços de cabimento não está configurado");

    log.debug("Cabimento request: servico={} parametros={}", servico, parametros);

    JsonNode resposta;
    try {
      resposta = restTemplate.postForObject(
          "%s/%s_api".formatted(baseUrl, servico),
          new HttpEntity<>(Map.of("_post%s_api".formatted(servico), parametros), cabecalhos()),
          JsonNode.class
      );
    } catch (RestClientException exception) {
      log.error("Unable to reach the cabimento service {}", servico, exception);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY, "Não foi possível contactar o serviço financeiro de cabimentos");
    }

    var linhas = resposta == null ? null : resposta.findValue(servico + "_row");
    var linha = linhas != null && linhas.isArray() ? linhas.get(0) : linhas;
    if (linha == null || !linha.isObject()) {
      log.error("Unexpected response from the cabimento service {}: {}", servico, resposta);
      throw IgrpResponseStatusException.of(
          HttpStatus.BAD_GATEWAY, "O serviço financeiro de cabimentos devolveu uma resposta inesperada");
    }
    return linha;
  }

  private static HttpHeaders cabecalhos() {
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    return headers;
  }

  private static String texto(JsonNode linha, String campo) {
    var n = linha.path(campo);
    return n.isMissingNode() || n.isNull() ? null : n.asText();
  }

  private static Long numero(JsonNode linha, String campo) {
    var t = texto(linha, campo);
    return StringUtils.hasText(t) ? new BigDecimal(t).longValue() : null;
  }

  /** O separador decimal depende do NLS da sessão Oracle do serviço. */
  private static BigDecimal valor(JsonNode linha, String campo) {
    var t = texto(linha, campo);
    return StringUtils.hasText(t) ? new BigDecimal(t.replace(',', '.')) : null;
  }
}
