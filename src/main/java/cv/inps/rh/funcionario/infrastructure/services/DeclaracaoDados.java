package cv.inps.rh.funcionario.infrastructure.services;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Dados das declarações que não estão no dossiê carregado: descontos do último processamento salarial fechado,
 * data de admissão e processo disciplinar em curso. SQL directo (Oracle 11g: ROWNUM, sem FETCH FIRST).
 */
@Component
@RequiredArgsConstructor
class DeclaracaoDados {

  /** Estados de um processamento salarial já fechado (validado definitivamente ou depois). */
  private static final List<String> PROCESSAMENTO_FECHADO = List.of("VALIDADO_DEFINITIVO", "CABIMENTADO", "AUTORIZADO");

  /** Movimento do valor líquido no processamento — não é desconto, é o que sobra. */
  private static final String LIQUIDO = "SALL";

  private final NamedParameterJdbcTemplate jdbc;

  /** Uma linha de desconto; {@code fim} só nos empréstimos (pagamento a terceiro com data de término). */
  record Desconto(String descricao, BigDecimal valor, LocalDate fim) {
  }

  /** Recibo do último processamento salarial (SAL) fechado do colaborador. */
  record Recibo(BigDecimal iliquido, BigDecimal liquido, List<Desconto> descontos) {
    BigDecimal totalDescontos() {
      return descontos.stream().map(Desconto::valor).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  Optional<Recibo> ultimoRecibo(Long funId) {
    var linhas = jdbc.queryForList("""
        SELECT g.descricao, g.short_desc, g.tipo, f.valor, e.data_fim, d.total_remuneracoes, d.tot_liquido
          FROM rh_t_proc_funcionarios d
          JOIN rh_t_pagamentos f ON f.prsal_id = d.id
          JOIN rh_t_def_pagamentos e ON e.id = f.defp_id
          JOIN inpssigof.rh_tipo_movimentos g ON g.id = e.tm_id
         WHERE d.id = (SELECT id FROM (
                 SELECT d2.id
                   FROM rh_t_proc_funcionarios d2
                   JOIN rh_t_proc_salarios c2 ON c2.id = d2.prsals_id
                   JOIN rh_t_tipos_relacionamento t2 ON t2.id = d2.tiprel_id
                  WHERE t2.fun_id = :funId
                    AND c2.tipo_processamento = 'SAL'
                    AND c2.estado IN (:fechado)
                    -- um processamento pode ter mais de uma linha do colaborador (ex.: contrato renovado no mês) e
                    -- só uma com pagamentos: a mais recente sem linhas não serve de recibo
                    AND EXISTS (SELECT 1 FROM rh_t_pagamentos f2 WHERE f2.prsal_id = d2.id)
                  ORDER BY c2.data_de DESC, d2.id DESC)
                WHERE ROWNUM = 1)
         ORDER BY f.id
        """, Map.of("funId", funId, "fechado", PROCESSAMENTO_FECHADO));
    if (linhas.isEmpty())
      return Optional.empty();

    var primeira = linhas.getFirst();
    BigDecimal liquido = numero(primeira.get("TOT_LIQUIDO"));
    var descontos = new ArrayList<Desconto>();
    for (var l : linhas) {
      var valor = numero(l.get("VALOR"));
      if (LIQUIDO.equals(l.get("SHORT_DESC"))) {
        liquido = valor;
        continue;
      }
      // Empréstimo = pagamento a terceiro (tipo PAG) com fim; os impostos (IMP) também têm fim, mas é o do contrato.
      var fim = "PAG".equals(l.get("TIPO")) && l.get("DATA_FIM") instanceof java.util.Date d
          ? new Date(d.getTime()).toLocalDate() : null;
      descontos.add(new Desconto(descricao((String) l.get("SHORT_DESC"), (String) l.get("DESCRICAO")), valor, fim));
    }
    return Optional.of(new Recibo(numero(primeira.get("TOTAL_REMUNERACOES")), liquido, descontos));
  }

  /**
   * Nome do desconto na declaração. O IUR e a Previdência saem com o nome dos modelos da DARH; a descrição em
   * INPSSIGOF.RH_TIPO_MOVIMENTOS perdeu os acentos ("Reten  o …", 124 movimentos) e não é nossa para corrigir.
   */
  static String descricao(String shortDesc, String descricao) {
    return switch (shortDesc == null ? "" : shortDesc) {
      case "IUR" -> "Imposto Único s/Rendimentos";
      case "INPS" -> "Previdência Social";
      default -> descricao;
    };
  }

  /** Início da primeira relação laboral ativa do colaborador ("neste Instituto desde …"). */
  Optional<LocalDate> dataAdmissao(Long funId) {
    var d = jdbc.queryForObject(
        "SELECT MIN(data_inicio) FROM rh_t_tipos_relacionamento WHERE fun_id = :funId AND estado = 'A'",
        Map.of("funId", funId), Date.class);
    return Optional.ofNullable(d).map(Date::toLocalDate);
  }

  /** Processo disciplinar validado e em curso hoje. */
  boolean temProcessoDisciplinarPendente(Long funId) {
    var n = jdbc.queryForObject("""
        SELECT COUNT(*) FROM rh_t_processo_disciplinar
         WHERE fun_id = :funId AND estado = 'A'
           AND (date_inic_pd IS NULL OR date_inic_pd <= TRUNC(SYSDATE))
           AND (date_fim_pd IS NULL OR date_fim_pd >= TRUNC(SYSDATE))
        """, Map.of("funId", funId), Integer.class);
    return n != null && n > 0;
  }

  private static BigDecimal numero(Object o) {
    return o == null ? null : new BigDecimal(o.toString());
  }
}
