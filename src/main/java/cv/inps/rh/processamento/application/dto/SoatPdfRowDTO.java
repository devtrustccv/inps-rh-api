package cv.inps.rh.processamento.application.dto;

import java.math.BigDecimal;

public record SoatPdfRowDTO(
    String nome,
    String tipoDocumento,
    String numeroDocumento,
    String dataValidadeDocumento,
    Long nif,
    String dataNascimento,
    String sexo,
    String situacao,
    String profissao,
    String aprendizEstagiario,
    BigDecimal horasSemana,
    String retribuicaoHoraDiaMes,
    BigDecimal retribuicaoHoraDiarioMensal,
    BigDecimal retribuicaoAnual,
    String temporariamenteEstrangeiro,
    String observacoes
) {

}
