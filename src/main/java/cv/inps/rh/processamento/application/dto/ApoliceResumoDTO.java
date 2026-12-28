package cv.inps.rh.processamento.application.dto;

import java.time.LocalDate;

/** Linha da "Lista Apólices SOAT": uma por número de apólice. {@code id} é o de uma das suas ilhas. */
public record ApoliceResumoDTO(Long id, String numeroApolice, LocalDate dataApolice) {
}
