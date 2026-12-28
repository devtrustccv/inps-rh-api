/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.processamento.interfaces.rest;

import cv.igrp.framework.core.domain.CommandBus;
import cv.igrp.framework.core.domain.QueryBus;
import cv.igrp.framework.stereotype.IgrpController;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.processamento.application.commands.CriarSoatCommand;
import cv.inps.rh.processamento.application.commands.FinalizarSoatCommand;
import cv.inps.rh.processamento.application.commands.RestaurarSoatCommand;
import cv.inps.rh.processamento.application.commands.SalvarDadosInstituicaoCommand;
import cv.inps.rh.processamento.application.commands.UpdateSoatDetalhesCommand;
import cv.inps.rh.processamento.application.commands.ValidarDetalheSoatCommand;
import cv.inps.rh.processamento.application.dto.DadosApoliceResponseDTO;
import cv.inps.rh.processamento.application.dto.DadosInstituicaoRequestDTO;
import cv.inps.rh.processamento.application.dto.DadosInstituicaoResponseDTO;
import cv.inps.rh.processamento.application.dto.UpdateDetalheSoatRequestDTO;
import cv.inps.rh.processamento.application.queries.*;
import cv.inps.rh.shared.application.constants.EstadoValidacao;
import cv.inps.rh.shared.application.dto.SuccessResponseDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@IgrpController
@RestController
@RequestMapping(path = "processamento/soat")
@Tag(
    name = "Processamento"
)
public class SoatController {


  private final QueryBus queryBus;
  private final CommandBus commandBus;

  public SoatController(QueryBus queryBus, CommandBus commandBus) {
    this.queryBus = queryBus;
    this.commandBus = commandBus;
  }

  @GetMapping(
  )
  @Operation(
      summary = "Get lista Soat",
      description = "Get lista Soat",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      implementation = WrapperListDTO.class,
                      type = "object")
              )
          )
      }
  )

  public ResponseEntity<WrapperListDTO> getListaFos(
      @RequestParam(value = "anoReferente", required = false) Integer anoReferente,
      @RequestParam(value = "mesReferente", required = false) Integer mesReferente,
      @RequestParam(value = "page", required = false, defaultValue = "0") String page,
      @RequestParam(value = "size", required = false, defaultValue = "20") String size
  ) {

    final var query = new GetSoatListQuery(anoReferente, mesReferente, Integer.valueOf(page), Integer.valueOf(size));

    return queryBus.handle(query);
  }

  @PostMapping("finalizar")
  @Operation(
      summary = "Finalizar Soat",
      description = "Finalizar Soat",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      type = "String")
              )
          )
      }
  )

  public ResponseEntity<Void> finalizarSoat(@RequestParam(value = "soatId") String soatId) {

    final var command = new FinalizarSoatCommand(soatId);

    return commandBus.send(command);

  }

  @PostMapping("registar")
  @Operation(
      summary = "Registar Soat",
      description = "Registar Soat",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      type = "String")
              )
          )
      }
  )
  public ResponseEntity<SuccessResponseDTO> criarSoat(
      @RequestParam(value = "ano") Integer ano,
      @RequestParam(value = "mes") Integer mes
  ) {

    final var command = new CriarSoatCommand(mes, ano);

    return commandBus.send(command);
  }

  @PostMapping("dados-instituicao")
  @Operation(
      summary = "Criar ou atualizar dados instituicao",
      description = "Criar ou atualizar dados instituicao",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      implementation = DadosInstituicaoResponseDTO.class,
                      type = "object")
              )
          )
      }
  )
  public ResponseEntity<DadosInstituicaoResponseDTO> salvarDadosInstituicao(
      @Valid @RequestBody DadosInstituicaoRequestDTO request) {

    final var command = new SalvarDadosInstituicaoCommand(request);

    return commandBus.send(command);
  }

  @GetMapping("dados-instituicao")
  @Operation(
      summary = "Get dados instituicao",
      description = "Gets dados instiruicao",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      implementation = DadosInstituicaoResponseDTO.class,
                      type = "object")
              )
          )
      }
  )
  public ResponseEntity<DadosInstituicaoResponseDTO> getDadosInstituicaoAtual() {

    final var query = new GetDadosInstituicaoAtualQuery();

    return queryBus.handle(query);
  }

  @GetMapping("dados-apolice")
  @Operation(
      summary = "Get dados apolices",
      description = "Gets dados apolice",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      implementation = DadosApoliceResponseDTO.class,
                      type = "array")
              )
          )
      }
  )
  public ResponseEntity<List<DadosApoliceResponseDTO>> getDadosApolicesAtivos(
      @RequestParam(value = "page", required = false, defaultValue = "0") String page,
      @RequestParam(value = "size", required = false, defaultValue = "20") String size
  ) {

    final var query = new GetDadosApolicesAtivosQuery(Integer.valueOf(page), Integer.valueOf(size));

    return queryBus.handle(query);
  }

  @GetMapping("/{soatId}/detalhes")
  @Operation(
      summary = "Get detalhes soat",
      description = "Get detalhes soat",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(
                      implementation = WrapperListDTO.class,
                      type = "array")
              )
          )
      }
  )
  public ResponseEntity<WrapperListDTO> getDetalhesSoat(
      @PathVariable(value = "soatId") String soatId,
      @RequestParam(value = "direcaoId", required = false) Long direcaoId,
      @RequestParam(value = "page", required = false, defaultValue = "0") String page,
      @RequestParam(value = "size", required = false, defaultValue = "20") String size
  ) {

    final var query = new GetDetalhesSoatQuery(soatId, direcaoId, Integer.valueOf(page), Integer.valueOf(size));

    return queryBus.handle(query);
  }

  @GetMapping(value = "ficheiro", produces = MediaType.APPLICATION_PDF_VALUE)
  @Operation(
      summary = "Download Soat Pdf",
      description = "Download Soat Pdf",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = MediaType.APPLICATION_PDF_VALUE)
          )
      }
  )
  public ResponseEntity<byte[]> downloadFicheiroSoat(
      @RequestParam(value = "soatId") String soatId,
      @RequestParam(value = "apoliceId") Long apoliceId) {

    return queryBus.handle(new DownloadSoatPdfQuery(soatId, apoliceId));
  }

  @PostMapping("detalhes")
  @Operation(
      summary = "Atualizar detalhes soat",
      description = "Atualizar detalhes soat",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json"
              )
          )
      }
  )
  public ResponseEntity<Void> updateDetalhesSoat(@Valid @RequestBody List<UpdateDetalheSoatRequestDTO> request) {

    final var command = new UpdateSoatDetalhesCommand(request);

    return commandBus.send(command);
  }

  @PostMapping("restaurar")
  @Operation(summary = "Restaurar Soat", description = "Apaga as alterações e volta a gerar o SOAT do mês")
  public ResponseEntity<SuccessResponseDTO> restaurarSoat(@RequestParam(value = "soatId") String soatId) {

    return commandBus.send(new RestaurarSoatCommand(soatId));
  }

  @PostMapping("detalhes/{detalheId}/validar")
  @Operation(summary = "Validar detalhe Soat", description = "Valida (SIM) ou rejeita (NAO) a alteração de um colaborador")
  public ResponseEntity<SuccessResponseDTO> validarDetalheSoat(
      @PathVariable(value = "detalheId") String detalheId,
      @RequestParam(value = "decisao") EstadoValidacao decisao) {

    return commandBus.send(new ValidarDetalheSoatCommand(detalheId, decisao));
  }

  @GetMapping("apolices")
  @Operation(summary = "Lista apólices Soat", description = "Apólices ativas, uma linha por número")
  public ResponseEntity<WrapperListDTO> getApolicesSoat(
      @RequestParam(value = "page", required = false, defaultValue = "0") Integer page,
      @RequestParam(value = "size", required = false, defaultValue = "20") Integer size) {

    return queryBus.handle(new GetApolicesSoatQuery(page, size));
  }

  @GetMapping("ficheiro-excel")
  @Operation(summary = "Download Soat Excel", description = "Ficheiro para a seguradora, com os colaboradores da apólice")
  public ResponseEntity<byte[]> downloadFicheiroSoatExcel(
      @RequestParam(value = "soatId") String soatId,
      @RequestParam(value = "apoliceId") Long apoliceId) {

    return queryBus.handle(new DownloadSoatExcelQuery(soatId, apoliceId));
  }
}
