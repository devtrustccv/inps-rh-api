# Processamento Salarial — alterações de API para o front-end

**Última actualização:** 2026-12-10 · **Base dos endpoints:** sem `api/v1` (`/processamento-salarial`, `/pesquisa`,
`/fos`)

Changelog das alterações feitas ao backend do Processamento Salarial. Cada secção diz o que mudou no
contrato e o que o ecrã tem de fazer. Spec de referência: `Especificação Tecnica Funcional - PROCESSAMENTO SALARIAL_23_10_2026.md`.

---

## 1. Bug report QA (22/10/2026) — PS-006, PS-017, PS-033, PS-018c, PS-024 (23/10/2026)

### 1.1 Lista Processamento — filtro Data Início / Data Fim (PS-006)

`GET /processamento-salarial?dataInicio=…&dataFim=…`

- O filtro passa a funcionar e compara as duas datas com `RH_T_PROC_SALARIOS.DATA_DE` (spec). `DATA_DE` é o
  **último dia do mês** processado, por isso "01/10 a 31/10" devolve os processamentos de 10-2026.
- Aceita `yyyy-MM-dd`, `dd-MM-yyyy`, `dd/MM/yyyy` e data com hora (`2026-10-01T00:00:00.000Z`, o que o ecrã
  envia hoje — usa-se só a parte da data).
- Antes, uma data com hora era ignorada sem aviso e a lista vinha toda.

| Caso | Resposta |
|---|---|
| `dataFim` < `dataInicio` | 400 *"Data Fim não pode ser anterior à Data Início."* |
| Data que não se percebe | 400 *"Data inválida em 'dataInicio': …"* |

### 1.2 Marcar N/Processar — coluna NIF (PS-017)

`GET /pesquisa/colaborador` — cada linha traz o campo novo **`nif`** (número, `RH_T_FUNCIONARIOS.NIF`).

**Ação front:** mapear a coluna NIF para `nif` (hoje está a ler um campo que não existia).

### 1.3 Processar Salário — Data Fim anterior à Data Início (PS-033)

`POST /processamento-salarial/processar` com `dataFim` < `dataInicio` → **400** *"Data Fim não pode ser anterior
à Data Início."*, sem criar nada (antes criava o processamento do mês da Data Início).

### 1.4 Validar Provisório — Quantidade e Diferença (PS-018)

`GET /processamento-salarial/processar/dados-validacao` — cada linha traz os campos novos:

| Campo | Tipo | Coluna do ecrã |
|---|---|---|
| `quantidadeFuncionarios` | número | Quantidade |
| `diferenca` | número | Diferença Salarial |

Atenção à grafia: estes dois vêm em **camelCase** (é como o procedimento os devolve); os restantes continuam
em snake_case. O **Tipo Movimento** já vinha preenchido em **`tipo_movimento`** — o ecrã tem de ler essa chave.

**Pendente da BD (DBA, PS-018d):** Valor Anterior/Atual saem trocados do procedimento e, na Somatória por Tipo
Movimento (`TIPO_MOVIMENTO`), a `diferenca` vem sempre 0. Não há nada a mudar no ecrã quando o DBA corrigir.

### 1.5 Lista FOS (PS-024)

`GET /fos`

- Novo parâmetro opcional **`mesReferencia`** (filtro Mês Referência): aceita `202604`, `2026-04` ou `2026/04`.
  Mês inválido → 400 *"Mês Referência inválido: … (formato AAAAMM)."*
- Ordem passa a ser do mês mais recente para o mais antigo (spec: `ORDER BY ano||mes DESC`).
- Os totais recalculados pelo backend (ao apagar uma linha da FOS) passam a ser gravados como inteiros, como o
  procedimento faz — antes ficava `"657680.0"` e a contribuição `161131.60`.

**Ação front:**
- Mostrar **`tipoEntregaDesc`** ("Substituição") em vez de `tipoEntrega` ("SUBST").
- Formatar Total Remuneração/Contribuição com separador de milhares.
- Acrescentar o filtro Mês Referência.

A FOS 18 (abril 2026, dados de teste) continua com `"657680.0"` gravado; só muda se for regenerada.

---

## 2. Resumo Processamento — valores formatados (25/10/2026)

`POST /processamento-salarial/resumo`

Cada linha de `remuneracao[]` e de `pagamento[]` traz agora, além dos números, o texto já formatado com
separador de milhares por espaço (`NumberUtils.spaceDecimalFormat`, sem casas decimais). Os campos numéricos
mantêm-se, sem alterações.

| Lista           | Campo numérico | Campo formatado (novo) | Exemplo                   |
|-----------------|----------------|------------------------|---------------------------|
| `remuneracao[]` | `quantidade`   | `quantidadeFormatada`  | `1234` → `"1 234"`        |
| `remuneracao[]` | `total`        | `totalFormatado`       | `1234567` → `"1 234 567"` |
| `pagamento[]`   | `quantidade`   | `quantidadeFormatada`  | `12` → `"12"`             |
| `pagamento[]`   | `valor`        | `valorFormatado`       | `98765` → `"98 765"`      |

Se o valor numérico for `null`, o campo formatado também vem `null`.

**Ação front:** mostrar os campos `*Formatad*` nas colunas Quantidade e Total/Valor do Resumo; continuar a usar
os numéricos para somas ou ordenação.

### 2.1 Detalhe Processamento — valor formatado

`GET /processamento-salarial/resumo/detalhes`

Cada linha de `content[]` traz `valorFormatado` (mesmo formato: `1234567` → `"1 234 567"`), além de `valor`.

**Ação front:** mostrar `valorFormatado` na coluna Valor do Detalhe.

Novo parâmetro opcional **`shortDesc`** (10/12/2026): filtra o detalhe pela descrição curta da linha. Sem ele, o
resultado é o de antes.

**Ação front:** ao abrir o detalhe, enviar o `shortDesc` da linha do Resumo.

---

## 3. Importação de Movimentos — validar com o id da lista e decisão única (25/11/2026)

### Porquê
A lista devolvia em `movimentoId` o id numérico (`"4"`), mas o validar procura pelo uuid: validar a partir do
ecrã dava sempre `400 "Invalid UUID string: 4"`. E o movimento ficava `A` desde a importação, por isso podia ser
validado várias vezes — cada vez criava outra remuneração/desconto e outra ligação ao vínculo.

### `GET /colaborador/movimentos`

| Campo | Antes | Depois |
|---|---|---|
| `content[].movimentoId` | id numérico (`"4"`) | **uuid** (`"01a214ac-bc0b-…"`) |

O ecrã não tem de mudar nada se já reenvia o `movimentoId` da lista no path do validar.

### `POST /colaborador/movimentos/{movimentoId}/validar`
- `{movimentoId}` = o `movimentoId` da lista (uuid).
- `validacao` só aceita **`SIM`** ou **`NAO`**; `CORRIGIR` (e qualquer outro) dá `400` — antes `CORRIGIR` era tratado
  como `SIM`.
- Estados (spec, Importação Movimentos): importado fica **`P`**; `SIM` → **`A`**; `NAO` → **`I`**.
- Decidir de novo um movimento já `A` ou `I` dá `400` "Este movimento já foi validado." / "… já foi rejeitado.",
  sem gravar nada.

### Lista — nome do ficheiro e nomes dos movimentos (spec, Lista Importados)

| Campo | Antes | Depois |
|---|---|---|
| `content[].nomeFicheiro` | sempre `""` | nome do ficheiro importado (ex.: `movimentos_2026_12.xlsx`) |
| `content[].movimentoRetencaoDesc` | ❌ não existia | nome do tipo de movimento de retenção (ou `null`) |
| `content[].movimentoRemuneracaoDesc` | ❌ não existia | nome do tipo de movimento de remuneração (ou `null`) |

`movimentoRetencao` / `movimentoRemuneracao` continuam a trazer o **id** do tipo de movimento (é o que o formulário
de validação reenvia); o ecrã mostra os `…Desc`.

### `POST /colaborador/importar-movimento` — coluna A passa a ser o Nº de Colaborador

| Coluna A do Excel | Antes | Depois |
|---|---|---|
| Identificação do colaborador | UUID do funcionário | **Número de colaborador** (`RH_T_FUNCIONARIOS.ID_COLABORADOR`), como o ficheiro de ginásio/cantina traz |

Erros novos por linha (400, nada gravado): `colaborador não encontrado (número N)`,
`o número de colaborador N corresponde a K colaboradores` (o número não é único na BD),
`número de colaborador inválido (x)`. Modelo actualizado em `docs/modelos/importacao_movimentos_modelo.xlsx`.

### Ficheiro com `CODIGO`, vínculo, estado e validação (26/11/2026)

**`POST /colaborador/importar-movimento`** — cada upload passa a ter um `CODIGO` (igual em todas as linhas do
ficheiro), guarda o nome da coluna B e o vínculo atual do colaborador, e cria **uma** validação pendente para o
ficheiro em `RH_T_VALIDACAO` (`REFERENCIA_NAME = IMPORTACAO_MOVIMENTO`, `REFERENCIA_ID = CODIGO`, sem colaborador).

**`GET /colaborador/movimentos`** — campos novos em `content[]`:

| Campo | Tipo | Descrição |
|---|---|---|
| `codigo` | Long | identificador do ficheiro (agrupa as linhas do mesmo upload) |
| `vinculoId` | Long | vínculo do colaborador na importação ("Vínculo (Situação)"; `null` se não tinha contrato atual) |
| `estado` | String | `P` pendente · `A` validado · `I` rejeitado |
| `estadoDesc` | String | descrição do estado |

O ecrã deve mostrar o validar só nas linhas `P` (as outras dão `400`).

**Validação do ficheiro** — fica `P` enquanto houver linhas por decidir e passa a `A` quando todas estiverem
decididas (validadas ou rejeitadas). A validação continua a ser feita linha a linha no ecrã da importação.

⚠️ **Lista geral de validações** (`GET /api/v1/funcionarios/validacoes`): a validação pendente do ficheiro aparece
lá com `referenciaName = "IMPORTACAO_MOVIMENTO"`, `referenciaId` = `codigo`, `idFuncionario = 0` e
`nomeColaborador` vazio. Ao abrir, o ecrã deve levar para a lista de movimentos importados filtrada por esse
`codigo` (ou não tratar esta referência ali).

### Tipos de movimento numéricos e situação até 50 caracteres (26/11/2026)
`RH_T_IMPORTACAO_MOVIMENTO.TP_MOV_RETENCAO` / `TP_MOV_REM` passaram a `NUMBER` e `SITUACAO` a `VARCHAR2(50)` na BD.
- **Importar:** as colunas C e D do Excel têm de ser o **id inteiro** do tipo de movimento (ou vazias); outro valor dá
  erro na linha (`Mov. Retenção inválido (x)` / `Mov. Remuneração inválido (x)`). A coluna I (Situação) aceita até 50
  caracteres; mais dá `Situação com mais de 50 caracteres`. Tudo ou nada, como antes.
- **Validar:** `movimentoRetencao` / `movimentoRemuneracao` continuam texto no JSON, mas têm de ser o id inteiro (ou
  vazio/`null`); outro valor dá `400` e a linha fica `P`.

### Fora desta alteração
Os campos "??" da spec para o desconto (`RHB_ID`, `REFERENCIA`, `NM_ENTIDADE`, `NU_CONTA`, `NIB`, `ENT_ID`)
ficam vazios até serem definidos.

---

## 4. Cabimento — eliminar, autorizar e consultar estado no serviço financeiro (10/12/2026)

Com a integração ligada (`ENABLE_CABIMENTATION=true`), eliminar e autorizar o cabimento passam a actuar
também no SIGOF. Se o serviço financeiro recusar, o estado do processamento não muda.

### `POST /processamento-salarial/processamento-acao`

- **`ELIMINAR_CABIMENTO`**: o campo `observacao` passa a ser **obrigatório** (motivo do estorno, até 100 caracteres).
- **`AUTORIZAR`**: o pedido não muda. O utilizador tem de ter id do SIGOF e permissão para autorizar.
- Com vários processamentos, cada um é gravado à parte: em caso de erro, os anteriores ficam feitos.
  Recarregar a lista também depois de um erro.

| Caso                                          | Resposta                                                          |
|-----------------------------------------------|-------------------------------------------------------------------|
| Motivo em falta ou com mais de 100 caracteres | 400 *"Para eliminar o cabimento indique o motivo na Observação…"* |
| Serviço financeiro recusa                     | 400 com a mensagem do serviço                                     |
| Serviço financeiro indisponível               | 502                                                               |

### `GET /processamento-salarial/{id}/cabimento/estado` (novo)

```json
{
  "cabimentoId": 4494603,
  "estado": "PAGO",
  "pago": "S",
  "valorTotal": 1000,
  "valorPago": 1000,
  "dataPagamento": "2026-12-04T14:30:00",
  "mensagem": "…"
}
```

- `pago`: `S` pago, `P` pago parcialmente, `E` emitido, `N` não pago.
- `estado`: `CABIMENTADO`, `AUTORIZADO`, `EM_PAGAMENTO`, `EMITIDO`, `PAGO_PARCIAL`, `PAGO`, `NEGADO`,
  `SEM_PAGAMENTO` ou `ANULADO`.
- Processamento sem cabimento → 400.
