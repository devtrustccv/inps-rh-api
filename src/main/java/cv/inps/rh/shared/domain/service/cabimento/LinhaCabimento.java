package cv.inps.rh.shared.domain.service.cabimento;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Uma linha do pedido de cabimento. Só o montante é sempre obrigatório; o beneficiário identifica-se
 * por um de {@code nif}, {@code nib} ou {@code entId}. Os opcionais só podem ir se o tipo os admitir
 * (CAMPOS_EDITAVEIS da parametrização do financeiro) — os nulos não são enviados.
 *
 * @param ccId      centro de custo; obrigatório nos tipos de entidade sem centro por omissão
 * @param dataMov   data do movimento (por omissão, hoje)
 * @param numeroMov referência própria, única por tipo (por omissão o serviço gera uma)
 * @param tipoMov   FAC, CON ou DUC (por omissão, o do tipo)
 * @param financo   financiador (por omissão, o do orçamento)
 */
public record LinhaCabimento(
    BigDecimal montante,
    String nif,
    String nib,
    Long entId,
    Long ccId,
    LocalDate dataMov,
    String descritivo,
    String numeroMov,
    String tipoMov,
    Long financo
) {

  /** Linha só com montante e NIF; os restantes campos ficam com o valor por omissão do serviço. */
  public static LinhaCabimento porNif(BigDecimal montante, String nif) {
    return new LinhaCabimento(montante, nif, null, null, null, null, null, null, null, null);
  }
}
