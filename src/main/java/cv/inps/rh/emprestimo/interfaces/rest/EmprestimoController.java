/* THIS FILE WAS GENERATED AUTOMATICALLY BY iGRP STUDIO. */
/* DO NOT MODIFY IT BECAUSE IT COULD BE REWRITTEN AT ANY TIME */

package cv.inps.rh.emprestimo.interfaces.rest;

import cv.igrp.framework.core.domain.CommandBus;
import cv.igrp.framework.core.domain.QueryBus;
import cv.igrp.framework.stereotype.IgrpController;
import cv.inps.rh.emprestimo.application.commands.*;
import cv.inps.rh.emprestimo.application.dto.*;
import cv.inps.rh.emprestimo.application.queries.*;
import cv.inps.rh.emprestimo.domain.service.constants.TipoPedido;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@IgrpController
@RestController
@RequestMapping(path = "emprestimo")
@Tag(
    name = "Emprestimo",
    description = "Módulo Empréstimo"
)
public class EmprestimoController {


  private final QueryBus queryBus;
  private final CommandBus commandBus;

  public EmprestimoController(QueryBus queryBus, CommandBus commandBus) {
          this.queryBus = queryBus;
          this.commandBus = commandBus;
  }
   @PostMapping(
   value = "info-emprestimo"
  )
  @Operation(
    summary = "Save configuracao info emprestimo",
    description = "Save configuracao info emprestimo",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveConfiguracaoInfoEmprestimo(@Valid @RequestBody List<InformacaoEmprestimoRequestDTO> saveConfiguracaoInfoEmprestimoRequest
    )
  {

      final var command = new SaveConfiguracaoInfoEmprestimoCommand(saveConfiguracaoInfoEmprestimoRequest);

      return commandBus.send(command);

  }

   @GetMapping(
   value = "info-emprestimo"
  )
  @Operation(
    summary = "Get configuracao emprestimo",
    description = "Get configuracao emprestimo",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = InformacaoEmprestimoRequestDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<List<InformacaoEmprestimoRequestDTO>> getConfiguracaoEmprestimo(
    )
  {

      final var query = new GetConfiguracaoEmprestimoQuery();

      return queryBus.handle(query);

  }

   @PostMapping(
  )
  @Operation(
    summary = "Save emprestimo",
    description = "Save emprestimo",
    responses = {
      @ApiResponse(
          responseCode = "201",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = IdDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<IdDTO> saveEmprestimo(@Valid @RequestBody PedidoEmprestimoRequestDTO saveEmprestimoRequest
    , @RequestParam(value = "emprestimoId", required = false) String emprestimoId)
  {

      final var command = new SaveEmprestimoCommand(saveEmprestimoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @GetMapping(
   value = "{emprestimoId}"
  )
  @Operation(
    summary = "Get emprestimo by id",
    description = "Get emprestimo by id",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = DetalhesEmprestimoDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<DetalhesEmprestimoDTO> getEmprestimoById(
       @PathVariable String emprestimoId)
  {

      final var query = new GetEmprestimoByIdQuery(emprestimoId);

      return queryBus.handle(query);

  }

   @GetMapping(
  )
  @Operation(
    summary = "Listar emprestimos",
    description = "Listar emprestimos",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = EmprestimoListDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<EmprestimoListDTO> listarEmprestimos(
    @RequestParam(value = "tipoEmprestimo", required = false) String tipoEmprestimo,
    @RequestParam(value = "direccaoId", required = false) String direccaoId,
    @RequestParam(value = "dataInicio", required = false) String dataInicio,
    @RequestParam(value = "dataFim", required = false) String dataFim,
    @RequestParam(value = "estadoEmprestimo", required = false) String estadoEmprestimo,
    @RequestParam(value = "page", required = false, defaultValue = "0") String page,
    @RequestParam(value = "size", required = false, defaultValue = "20") String size,
    @RequestParam(value = "funcionarioId", required = false) String funcionarioId)
  {

    final var query = new ListarEmprestimosQuery(tipoEmprestimo, direccaoId, dataInicio, dataFim, estadoEmprestimo, page, size, funcionarioId);

      return queryBus.handle(query);

  }

   @PostMapping(
   value = "/{emprestimoId}/analise-rh-pedido"
  )
  @Operation(
    summary = "Save decisao analise",
    description = "Save decisao analise",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveDecisaoAnalise(@Valid @RequestBody AnaliseRhRequestDTO saveDecisaoAnaliseRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new SaveDecisaoAnaliseCommand(saveDecisaoAnaliseRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/analise-financeiro-pedido"
  )
  @Operation(
    summary = "Save decisao analise financeira",
    description = "Save decisao analise financeira",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveDecisaoAnaliseFinanceira(@Valid @RequestBody AnaliseFinanceiroRequestDTO saveDecisaoAnaliseFinanceiraRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new SaveDecisaoAnaliseFinanceiraCommand(saveDecisaoAnaliseFinanceiraRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/autorizar-comissao-executiva-pedido"
  )
  @Operation(
    summary = "Autorizar comissao executiva",
    description = "Autorizar comissao executiva",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> autorizarComissaoExecutiva(@Valid @RequestBody AutorizacaoComissaoExecutivaDTO autorizarComissaoExecutivaRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new AutorizarComissaoExecutivaCommand(autorizarComissaoExecutivaRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/elaborar-contrato-pedido"
  )
  @Operation(
    summary = "Elaborar contrato",
    description = "Elaborar contrato",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> elaborarContrato(@Valid @RequestBody ElaboracaoContratoRequestDTO elaborarContratoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new ElaborarContratoCommand(elaborarContratoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @GetMapping(
   value = "{emprestimoId}/plano-financeiro"
  )
  @Operation(
    summary = "Get plano financeiro",
    description = "Get plano financeiro",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = PlanoFinanceiroDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<PlanoFinanceiroDTO> getPlanoFinanceiro(
       @PathVariable String emprestimoId)
  {

      final var query = new GetPlanoFinanceiroQuery(emprestimoId);

      return queryBus.handle(query);

  }

   @PostMapping(
   value = "{emprestimoId}/plano-financeiro"
  )
  @Operation(
    summary = "Gerar plano financeiro",
    description = "Gerar plano financeiro",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = PlanoFinanceiroRowDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<List<PlanoFinanceiroRowDTO>> gerarPlanoFinanceiro(
       @PathVariable String emprestimoId)
  {

      final var command = new GerarPlanoFinanceiroCommand(emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
       value = "outro/{tipoPedido}/{tipoEmprestimo}"
  )
  @Operation(
    summary = "Save fundo social",
    description = "Save fundo social",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

   public ResponseEntity<String> saveFundoSocial(
       @PathVariable TipoPedido tipoPedido,
       @PathVariable TipoPedido tipoEmprestimo,
       @Valid @RequestBody List<FundoSocialRequestDTO> saveFundoSocialRequest
    )
  {

    final var command = new SaveFundoSocialCommand(tipoPedido, tipoEmprestimo, saveFundoSocialRequest);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/validar"
  )
  @Operation(
    summary = "Validar emprestimo",
    description = "Validar emprestimo (Fundo Social / Recuperacao)",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> validarEmprestimo(@Valid @RequestBody ValidarEmprestimoRequestDTO validarEmprestimoRequest
    , @PathVariable String emprestimoId)
  {

    final var command = new ValidarEmprestimoCommand(emprestimoId, validarEmprestimoRequest);

      return commandBus.send(command);

  }

   @GetMapping(
   value = "{emprestimoId}/historico-pagamento"
  )
  @Operation(
    summary = "Get historico pagamento",
    description = "Get historico pagamento",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = HistoricoPagamentoDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<HistoricoPagamentoDTO> getHistoricoPagamento(
       @PathVariable String emprestimoId)
  {

      final var query = new GetHistoricoPagamentoQuery(emprestimoId);

      return queryBus.handle(query);

  }

   @GetMapping(
   value = "{emprestimoId}/versoes"
  )
  @Operation(
    summary = "Get versoes do emprestimo",
    description = "Empréstimo inicial e subprocessos (Amortização / Renegociação) do mesmo pedido, por versão",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              array = @ArraySchema(schema = @Schema(implementation = EmprestimoVersaoDTO.class))
          )
      )
    }
  )

  public ResponseEntity<List<EmprestimoVersaoDTO>> getEmprestimoVersoes(
       @PathVariable String emprestimoId)
  {

      final var query = new GetEmprestimoVersoesQuery(emprestimoId);

      return queryBus.handle(query);

  }

   @GetMapping(
   value = "{emprestimoId}/simular-renegociacao"
  )
  @Operation(
    summary = "Simular plano da renegociacao",
    description = "Plano que o Pedido de Renegociação vai gerar (prestações pagas + novas), sem gravar",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              array = @ArraySchema(schema = @Schema(implementation = PlanoFinanceiroRowDTO.class))
          )
      )
    }
  )

  public ResponseEntity<List<PlanoFinanceiroRowDTO>> getSimulacaoRenegociacao(
       @PathVariable String emprestimoId
    , @RequestParam(value = "tipoSituacao") String tipoSituacao
    , @RequestParam(value = "valorReforco", required = false) String valorReforco
    , @RequestParam(value = "numeroPrestacao", required = false) String numeroPrestacao)
  {

      final var query = new GetSimulacaoRenegociacaoQuery(emprestimoId, tipoSituacao, valorReforco, numeroPrestacao);

      return queryBus.handle(query);

  }

   @PostMapping(
   value = "/pedido-adiantamento"
  )
  @Operation(
    summary = "Save pedidos adiantamento",
    description = "Save pedidos adiantamento",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = IdDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<IdDTO> savePedidosAdiantamento(@Valid @RequestBody PedidoAdiantamentoRequestDTO savePedidosAdiantamentoRequest
    )
  {

      final var command = new SavePedidosAdiantamentoCommand(savePedidosAdiantamentoRequest);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/analise-rh-adiantamento"
  )
  @Operation(
    summary = "Save decisao analise rh adiantamento",
    description = "Save decisao analise rh adiantamento",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveDecisaoAnaliseRhAdiantamento(@Valid @RequestBody AnaliseRhAdiantamentoRequestDTO saveDecisaoAnaliseRhAdiantamentoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new SaveDecisaoAnaliseRhAdiantamentoCommand(saveDecisaoAnaliseRhAdiantamentoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/verificar-pedido-adiantamento"
  )
  @Operation(
    summary = "Verificar pedido adiantamento",
    description = "Verificar pedido adiantamento",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> verificarPedidoAdiantamento(@Valid @RequestBody VerificarAdiantamentoRequestDTO verificarPedidoAdiantamentoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new VerificarPedidoAdiantamentoCommand(verificarPedidoAdiantamentoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "{emprestimoId}/anexar-comprovativo"
  )
  @Operation(
    summary = "Anexar comprovativo pagamento",
    description = "Anexar comprovativo pagamento",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> anexarComprovativoPagamento(@Valid @RequestBody DocumentoDTO anexarComprovativoPagamentoRequest
    , @RequestParam(value = "action", required = false) String action
    , @PathVariable String emprestimoId)
  {

      final var command = new AnexarComprovativoPagamentoCommand(anexarComprovativoPagamentoRequest, action, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/analise-rh-reforco"
  )
  @Operation(
    summary = "Save decisao analise reforco",
    description = "Save decisao analise reforco",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveDecisaoAnaliseReforco(@Valid @RequestBody AnaliseRhRequestDTO saveDecisaoAnaliseReforcoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new SaveDecisaoAnaliseReforcoCommand(saveDecisaoAnaliseReforcoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/analise-financeiro-reforco"
  )
  @Operation(
    summary = "Save decisao analise financeira reforco",
    description = "Save decisao analise financeira reforco",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> saveDecisaoAnaliseFinanceiraReforco(@Valid @RequestBody AnaliseFinanceiroRequestDTO saveDecisaoAnaliseFinanceiraReforcoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new SaveDecisaoAnaliseFinanceiraReforcoCommand(saveDecisaoAnaliseFinanceiraReforcoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/elaborar-contrato-reforco"
  )
  @Operation(
    summary = "Elaborar contrato reforco",
    description = "Elaborar contrato reforco",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> elaborarContratoReforco(@Valid @RequestBody ElaboracaoContratoRequestDTO elaborarContratoReforcoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new ElaborarContratoReforcoCommand(elaborarContratoReforcoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/{emprestimoId}/autorizar-comissao-executiva-reforco"
  )
  @Operation(
    summary = "Autorizar comissao executiva reforco",
    description = "Autorizar comissao executiva reforco",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = String.class,
                  type = "String")
          )
      )
    }
  )

  public ResponseEntity<String> autorizarComissaoExecutivaReforco(@Valid @RequestBody AutorizacaoComissaoExecutivaDTO autorizarComissaoExecutivaReforcoRequest
    , @PathVariable String emprestimoId)
  {

      final var command = new AutorizarComissaoExecutivaReforcoCommand(autorizarComissaoExecutivaReforcoRequest, emprestimoId);

      return commandBus.send(command);

  }

   @PostMapping(
   value = "/pedido-reforco"
  )
  @Operation(
    summary = "Save pedidos reforco",
    description = "Save pedidos reforco",
    responses = {
      @ApiResponse(
          responseCode = "200",

          content = @Content(
              mediaType = "application/json",
              schema = @Schema(
                  implementation = IdDTO.class,
                  type = "object")
          )
      )
    }
  )

  public ResponseEntity<IdDTO> savePedidosReforco(@Valid @RequestBody PedidoReforcoRequestDTO savePedidosReforcoRequest
    )
  {

      final var command = new SavePedidosReforcoCommand(savePedidosReforcoRequest);

      return commandBus.send(command);

  }

  // Confirmação manual do pagamento (Cabimentado → Ativo) até existir o job de confirmação.
  @PostMapping("/{emprestimoId}/confirmar-pagamento")
  public ResponseEntity<Void> confirmarPagamento(
      @PathVariable String emprestimoId,
      @RequestBody @Valid cv.inps.rh.emprestimo.application.dto.ConfirmarPagamentoData data
  ) {
    final var command = new cv.inps.rh.emprestimo.application.commands.ConfirmarPagamentoEmprestimoCommand(emprestimoId, data);
    return commandBus.send(command);
  }

  @PostMapping("/{emprestimoId}/estado")
  public ResponseEntity<Void> changeStatus(
      @PathVariable String emprestimoId,
      @RequestBody @Valid ChangeStatusData data

  ) {

    final var command = new MudarEstadoEmprestimoCommand(emprestimoId, data);

    return commandBus.send(command);
  }

}
