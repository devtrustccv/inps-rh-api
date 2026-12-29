package cv.inps.rh.configuracao.application.utils;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public class ConfigurationUtils {

  private ConfigurationUtils() {
  }

  public static Integer parseFlag(String value) {
    return StringUtils.hasText(value) ? Integer.parseInt(value) : null;
  }

  public static PageRequest buildDefaultPageRequest(Map<String, String> filters) {

    var page = filters.getOrDefault("page", "0");
    var size = filters.getOrDefault("size", "30");

    return PageRequest.of(
        Integer.parseInt(page),
        Integer.parseInt(size)
    );
  }

  /**
   * Como {@link #buildDefaultPageRequest(Map)}, com ordenação pedida pelo cliente em {@code sort=campo,asc|desc}.
   * {@code camposOrdenaveis} traduz o nome do campo da lista (DTO) para o atributo da entidade; campos fora do mapa
   * são ignorados (sem ordenação), para não expor nem rebentar com atributos inexistentes.
   */
  public static PageRequest buildDefaultPageRequest(Map<String, String> filters, Map<String, String> camposOrdenaveis) {
    var base = buildDefaultPageRequest(filters);
    var sort = parseSort(filters.get("sort"), camposOrdenaveis);
    return sort.isSorted() ? base.withSort(sort) : base;
  }

  public static Sort parseSort(String sortParam, Map<String, String> camposOrdenaveis) {
    if (!StringUtils.hasText(sortParam) || camposOrdenaveis == null) return Sort.unsorted();
    var partes = sortParam.split(",");
    var atributo = camposOrdenaveis.get(partes[0].trim());
    if (atributo == null) return Sort.unsorted();
    var desc = partes.length > 1 && "desc".equalsIgnoreCase(partes[1].trim());
    return Sort.by(desc ? Sort.Direction.DESC : Sort.Direction.ASC, atributo);
  }

  /** Código comparável (sem espaços nas pontas, maiúsculas) para a validação de duplicados. */
  public static String normalizarCodigo(String codigo) {
    return codigo == null ? null : codigo.trim().toUpperCase();
  }

  public static String normalizeAndSetToLowerCaseText(String input) {

    if (Objects.isNull(input))
      return null;

    var normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFD);
    var pattern = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

    return pattern.matcher(normalized).replaceAll("").toLowerCase();
  }

}
