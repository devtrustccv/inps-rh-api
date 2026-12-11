/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.processamento.interfaces.rest;

import cv.igrp.framework.core.domain.CommandBus;
import cv.igrp.framework.core.domain.QueryBus;
import cv.igrp.framework.stereotype.IgrpController;
import cv.inps.rh.configuracao.application.services.model.WrapperListDTO;
import cv.inps.rh.processamento.application.commands.*;
import cv.inps.rh.processamento.application.dto.*;
import cv.inps.rh.processamento.application.queries.*;
import cv.inps.rh.shared.application.dto.ProcedureMsgDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@IgrpController
@RestController
@RequestMapping(path = "processamento-salarial")
@Tag(name = "Processamento", description = "Processamento Salarial")
public class ProcessoSalarialController {

  private final QueryBus queryBus;
  private final CommandBus commandBus;

  public ProcessoSalarialController(QueryBus queryBus, CommandBus commandBus) {
    this.queryBus = queryBus;
    this.commandBus = commandBus;
  }

  @PostMapping(value = "/folha/funcionarios/excluir")
  @Operation(
      summary = "Remover funcionarios processamento salarial",
      description = "Remover funcionarios processamento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> removerFuncionariosProcessamentoSalarial(
      @Valid @RequestBody MarcarNaoProcessadoRequestDTO removerFuncionariosProcessamentoSalarialRequest
  ) {
    final var command = new RemoverFuncionariosProcessamentoSalarialCommand(
        removerFuncionariosProcessamentoSalarialRequest
    );

    return commandBus.send(command);
  }

  @PostMapping(value = "/folha/funcionarios/incluir")
  @Operation(
      summary = "Incluir funcionarios processamento salarial",
      description = "Incluir funcionarios processamento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> incluirFuncionariosProcessamentoSalarial(
      @Valid @RequestBody MarcarNaoProcessadoRequestDTO incluirFuncionariosProcessamentoSalarialRequest
  ) {
    final var command = new IncluirFuncionariosProcessamentoSalarialCommand(
        incluirFuncionariosProcessamentoSalarialRequest
    );

    return commandBus.send(command);
  }

  @GetMapping
  @Operation(
      summary = "Get processamento salarial",
      description = "Get processamento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = WrapperProcessamentoSalarialDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<WrapperProcessamentoSalarialDTO> getProcessamentoSalarial(
      @RequestParam(value = "dataInicio", required = false) String dataInicio,
      @RequestParam(value = "dataFim", required = false) String dataFim,
      @RequestParam(value = "direcaoId", required = false) String direcaoId,
      @RequestParam(value = "tipo", required = false) String tipo,
      @RequestParam(value = "estado", required = false) String estado,
      @RequestParam(value = "page", required = false, defaultValue = "0") String page,
      @RequestParam(value = "size", required = false, defaultValue = "20") String size
  ) {
    final var query = new GetProcessamentoSalarialQuery(dataInicio, dataFim, direcaoId, tipo, estado, page, size);

    return queryBus.handle(query);
  }

  @PostMapping(value = "processamento-acao")
  @Operation(
      summary = "Executar acao no processamento",
      description = "Executar acao no processamento",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = ProcedureMsgDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<ProcedureMsgDTO> executarAcaoNoProcessamento(
      @Valid @RequestBody ProcessamentoActionRequestDTO executarAcaoNoProcessamentoRequest
  ) {
    final var command = new ExecutarAcaoNoProcessamentoCommand(executarAcaoNoProcessamentoRequest);

    return commandBus.send(command);
  }

  @PostMapping(value = "processar")
  @Operation(
      summary = "Processar salario",
      description = "Processar salario",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = ProcedureMsgDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<ProcedureMsgDTO> processarSalario(
      @Valid @RequestBody ProcessamentoSalarioRequestDTO processarSalarioRequest
  ) {
    final var command = new ProcessarSalarioCommand(processarSalarioRequest);

    return commandBus.send(command);
  }

  @PostMapping(value = "resumo")
  @Operation(
      summary = "Get resumo processamento",
      description = "Get resumo processamento",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = ResumoProcessamentoDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<ResumoProcessamentoDTO> getResumoProcessamento(
      @Valid @RequestBody ProcessamentoIdsDTO getResumoProcessamentoRequest
  ) {
    final var command = new GetResumoProcessamentoCommand(getResumoProcessamentoRequest);

    return commandBus.send(command);
  }

  @GetMapping(value = "resumo/detalhes")
  @Operation(
      summary = "Get detalhes processamento",
      description = "Get detalhes processamento",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = DetalhesProcessamentoDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<DetalhesProcessamentoDTO> getDetalhesProcessamento(
      @RequestParam(value = "tipoMovimento") String tipoMovimento,
      @RequestParam(value = "procSalId") String procSalId,
      @RequestParam(value = "tipoDetalhe") String tipoDetalhe,
      @RequestParam(value = "idItemActo") Long idItemActo,
      @RequestParam(value = "shortDesc", required = false) String shortDesc
  ) {
    final var query = new GetDetalhesProcessamentoQuery(tipoMovimento, procSalId, tipoDetalhe, idItemActo, shortDesc);

    return queryBus.handle(query);
  }

  @GetMapping(value = "{procSalId}/cabimento/estado")
  @Operation(
      summary = "Get estado cabimento",
      description = "Consulta no serviço financeiro a situação do cabimento do processamento e se já está pago",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = EstadoCabimentoDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<EstadoCabimentoDTO> getEstadoCabimento(
      @PathVariable(value = "procSalId") Long procSalId
  ) {
    final var query = new GetEstadoCabimentoQuery(procSalId);

    return queryBus.handle(query);
  }

  @GetMapping(value = "processar/dados-validacao")
  @Operation(
      summary = "Get dados validacao",
      description = "Get dados validacao",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = DadosValidacaoDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<List<DadosValidacaoDTO>> getDadosValidacao(
      @RequestParam(value = "tipoValidacao") String tipoValidacao,
      @RequestParam(value = "processamentoIds") List<String> processamentoIds
  ) {
    final var query = new GetDadosValidacaoQuery(tipoValidacao, processamentoIds);

    return queryBus.handle(query);
  }

  @GetMapping(value = "subsidio-natal")
  @Operation(
      summary = "Get subsidio natal",
      description = "Get subsidio natal",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = SubsidioNatalResponseDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<WrapperListDTO> getSubsidioNatal(
      @RequestParam(value = "direcaoId", required = false) Long direcaoId,
      @RequestParam(value = "funcionarioId", required = false) Long funcionarioId,
      @RequestParam(value = "anoProcessamento", required = false) Long anoProcessamento,
      @RequestParam(value = "page", required = false, defaultValue = "0") Integer page,
      @RequestParam(value = "size", required = false, defaultValue = "20") Integer size
  ) {
    final var query = new GetSubsidioNatalQuery(direcaoId, funcionarioId, anoProcessamento, page, size);

    return queryBus.handle(query);
  }

  @GetMapping(value = "subsidio-feria")
  @Operation(
      summary = "Get subsidio ferias",
      description = "Get subsidio ferias",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = SubsidioFeriasResponseDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<List<SubsidioFeriasResponseDTO>> getSubsidioFerias(
      @RequestParam(value = "direcaoId", required = false) Long direcaoId,
      @RequestParam(value = "funcionarioId", required = false) Long funcionarioId,
      @RequestParam(value = "ano", required = false) Integer ano,
      @RequestParam(value = "page", required = false, defaultValue = "0") Integer page,
      @RequestParam(value = "size", required = false, defaultValue = "20") Integer size
  ) {
    final var query = new GetSubsidioFeriasQuery(direcaoId, funcionarioId, ano, page, size);

    return queryBus.handle(query);
  }

  @PostMapping(value = "activar-inactivar-subsidio-natal")
  @Operation(
      summary = "Ativar inactivar subsidio natal",
      description = "Ativar inactivar subsidio natal",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> ativarInactivarSubsidioNatal(
      @Valid @RequestBody AtivarInativarSubsidioNatalDTO ativarInactivarSubsidioNatalRequest
  ) {
    final var command = new AtivarInactivarSubsidioNatalCommand(ativarInactivarSubsidioNatalRequest);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-natal/change-status")
  @Operation(
      summary = "Ativar inativar subsidios natal",
      description = "Troca FLG_ATIVO_INACTIVO (A <-> I) dos subsídios de Natal selecionados.",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = Map.class))
          ),
      }
  )
  public ResponseEntity<Map<String, Object>> alterarEstadoSubsidioNatal(
      @Valid @RequestBody SubsidioNatalIdsRequestDTO request
  ) {
    final var command = new AlterarEstadoSubsidioNatalCommand(request);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-natal/validar")
  @Operation(
      summary = "Validar subsidios natal",
      description = "Valida (ESTADO P -> A) os subsídios de Natal selecionados.",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = Map.class))
          ),
      }
  )
  public ResponseEntity<Map<String, Object>> validarSubsidioNatal(
      @Valid @RequestBody SubsidioNatalIdsRequestDTO request
  ) {
    final var command = new ValidarSubsidioNatalCommand(request);

    return commandBus.send(command);
  }

  @PutMapping(value = "subsidio-natal/{subsidioId}")
  @Operation(
      summary = "Editar subsidio natal",
      description = "Altera Valor Subsídio e/ou Prenda de Natal com motivo obrigatório: o registo passa a E e cria-se um novo em P.",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = Map.class))
          ),
      }
  )
  public ResponseEntity<Map<String, Object>> editarSubsidioNatal(
      @PathVariable Long subsidioId,
      @RequestBody SubsidioNatalEditarRequestDTO request
  ) {
    final var command = new EditarSubsidioNatalCommand(subsidioId, request);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-feria/change-status")
  @Operation(
      summary = "Ativar inativar subsidios ferias",
      description = "Troca FLG_ATIVO_INACTIVO (A <-> I) dos subsídios de Férias selecionados, numa só transação.",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = Map.class))
          ),
      }
  )
  public ResponseEntity<Map<String, Object>> alterarEstadoSubsidiosFerias(
      @Valid @RequestBody SubsidioFeriasIdsRequestDTO request
  ) {
    final var command = new AlterarEstadoSubsidiosFeriasCommand(request);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-feria/validar")
  @Operation(
      summary = "Validar subsidios ferias",
      description = "Valida (ESTADO P -> A) os subsídios de Férias selecionados, numa só transação.",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = Map.class))
          ),
      }
  )
  public ResponseEntity<Map<String, Object>> validarSubsidiosFerias(
      @Valid @RequestBody SubsidioFeriasIdsRequestDTO request
  ) {
    final var command = new ValidarSubsidiosFeriasCommand(request);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-feria/change-status/{subsidioId}")
  @Operation(
      summary = "Ativar inactivar subsidio ferias",
      description = "Ativar inactivar subsidio ferias",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> ativarInactivarSubsidioFerias(@PathVariable Long subsidioId) {

    final var command = new AtivarInativarSubsidioFeriasCommand(subsidioId);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-feria/{subsidioId}/validar")
  @Operation(
      summary = "Validar subsidio ferias",
      description = "Validar subsidio ferias",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> validarSubsidioFerias(@PathVariable Long subsidioId) {

    final var command = new ValidarSubsidioFeriasCommand(subsidioId);

    return commandBus.send(command);
  }

  @PostMapping(value = "subsidio-feria/calcular/{ano}")
  @Operation(
      summary = "Calcular subsidio ferias",
      description = "Calcular subsidio ferias",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> validarSubsidioFerias(@PathVariable Integer ano) {

    final var command = new CalcularSubsidioFeriasCommand(ano);

    return commandBus.send(command);
  }

  @GetMapping(value = "subsidio-feria/detalhes")
  @Operation(
      summary = "Get detalhes subsidio ferias",
      description = "Get detalhes subsidio ferias",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = SubsidioFeriaDetalheFullDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<SubsidioFeriaDetalheFullDTO> getDetalhesSubsidioFerias(
      @RequestParam(value = "ano") Integer ano,
      @RequestParam(value = "funId") Long funId
  ) {
    final var query = new GetDetalhesSubsidioFeriasQuery(funId, ano);

    return queryBus.handle(query);
  }

  @GetMapping(value = "aumento-salarial")
  @Operation(
      summary = "Get lista aumento salarial",
      description = "Get lista aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = AumentoListDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<AumentoListDTO> getListaAumentoSalarial(
      @RequestParam(value = "ano", required = false) Integer ano,
      @RequestParam(value = "page", required = false, defaultValue = "0") Integer page,
      @RequestParam(value = "size", required = false, defaultValue = "20") Integer size
  ) {
    final var query = new GetListaAumentoSalarialQuery(ano, page, size);

    return queryBus.handle(query);
  }

  @PostMapping(value = "aumento-salarial")
  @Operation(
      summary = "Save aumento salarial",
      description = "Save aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> saveAumentoSalarial(
      @Valid @RequestBody AumentoSalarialRequestDTO saveAumentoSalarialRequest
  ) {
    final var command = new SaveAumentoSalarialCommand(saveAumentoSalarialRequest);

    return commandBus.send(command);
  }

  @PostMapping(value = "aumento-salarial/{aumentoSalarialId}/validar/{estadoValidacao}")
  @Operation(
      summary = "Validar aumento salarial",
      description = "Validar aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> validarAumentoSalarial(
      @PathVariable(value = "aumentoSalarialId") String aumentoSalarialId,
      @PathVariable(value = "estadoValidacao") String estadoValidacao
  ) {
    final var command = new ValidarAumentoSalarialCommand(aumentoSalarialId, estadoValidacao);

    return commandBus.send(command);
  }

  @GetMapping(value = "aumento-salarial/{aumentoSalarialId}")
  @Operation(
      summary = "Get detalhes aumento salarial",
      description = "Get detalhes aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = AumentoSalarialResponseDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<AumentoSalarialResponseDTO> getDetalhesAumentoSalarial(
      @PathVariable(value = "aumentoSalarialId") String aumentoSalarialId
  ) {
    final var query = new GetDetalhesAumentoSalarialQuery(aumentoSalarialId);

    return queryBus.handle(query);
  }

  @PutMapping(value = "aumento-salarial/{aumentoSalarialId}")
  @Operation(
      summary = "Update aumento salarial",
      description = "Update aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(mediaType = "application/json", schema = @Schema(implementation = String.class))
          ),
      }
  )
  public ResponseEntity<String> updateAumentoSalarial(
      @Valid @RequestBody AumentoSalarialRequestDTO updateAumentoSalarialRequest,
      @PathVariable(value = "aumentoSalarialId") String aumentoSalarialId
  ) {
    final var command = new UpdateAumentoSalarialCommand(updateAumentoSalarialRequest, aumentoSalarialId);

    return commandBus.send(command);
  }

  @GetMapping(value = "aumento-salarial/colaboradores")
  @Operation(
      summary = "Get colabores aumento salarial",
      description = "Get colabores aumento salarial",
      responses = {
          @ApiResponse(
              responseCode = "200",
              content = @Content(
                  mediaType = "application/json",
                  schema = @Schema(implementation = ColaboradorAumentoDTO.class)
              )
          ),
      }
  )
  public ResponseEntity<ColaboradorAumentoDTO> getColaboresAumentoSalarial(
      @RequestParam(value = "aumentoSalarialId") String aumentoSalarialId,
      @RequestParam(value = "direcaoId", required = false) Long direcaoId,
      @RequestParam(value = "organicaId", required = false) Long organicaId,
      @RequestParam(value = "page", required = false, defaultValue = "0") Integer page,
      @RequestParam(value = "size", required = false, defaultValue = "20") Integer size
  ) {
    final var query = new GetColaboresAumentoSalarialQuery(aumentoSalarialId, direcaoId, organicaId, page, size);

    return queryBus.handle(query);
  }
}
