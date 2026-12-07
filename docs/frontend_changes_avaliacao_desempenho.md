# Avaliação de Desempenho — alterações de API

## 2026-12-07 — Avaliação final directa (contratados) nasce Concluída

`POST /avaliacao-desempenho/avaliacoes/avaliacao-final` grava a avaliação com `ESTADO = 'C'` (antes `'A'`, que o
backend descrevia como "Rascunho" e o badge do front como "Ativo"). Na lista vem `estado = "C"` e
`estadoDescricao = "Concluído"`; o badge do front (`getAvaliacaoStatusBadge`) já mostra "Concluído". Sem mudança de BD
(as linhas já gravadas em dev com `'A'` ficam como estão).

`GET /avaliacao-desempenho/avaliacoes/{uuid}/avaliacao-final` de uma avaliação directa devolve a nota gravada em
`avaliacaoExpressivaQuantitativa` (e a qualitativa da escala) com `periodos: []` — antes vinha tudo `null`.

## 2026-10-29 — Mensagens de erro legíveis (bateria AVD como cliente)

Os status HTTP **não mudam**; só o texto do `title`/`detail`, que passa a ser frase para o utilizador.

| Antes | Agora | Onde |
|---|---|---|
| `title` *"AvaliacaoEntity not found for id: …"* (e o mesmo para manual, escala, cargo, direção, colaborador, parametrização…) | *"A avaliação indicada não existe (id …)."* | 404 de todos os módulos |
| *"ParamObjetivoDetEntity not found for ano: 2099"* | *"Não existe parametrização da avaliação de desempenho para o ano 2099. Configure (ou clone) os componentes desse ano primeiro."* | `POST .../avaliacoes/objectivos` |
| *"ParamObjetivo não encontrado: id=… para o ano …"* | *"O objectivo indicado (paramId …) não faz parte da parametrização da avaliação de 2031."* (idem competência/atitude) | `POST .../avaliacoes/objectivos` |
| `title` *"Malformed JSON request"* + `detail` técnico do Jackson | `title` *"Dados inválidos no pedido"*, `detail` *"O campo «dataInicio» tem de ser uma data no formato AAAA-MM-DD (recebido: «30/03/2031»)."* | todos os módulos |
| Parâmetro de query em falta (ex. `periodicidade`) → corpo por defeito do Spring sem mensagem | `title` *"O parâmetro «periodicidade» é obrigatório."* | todos os módulos |
| Parâmetro com tipo errado (`ano=abc`) → *"For input string: "abc""* | *"O parâmetro «ano» tem de ser um número (recebido: «abc»)."* | todos os módulos |
| Escala: *"quantitativaDe não pode ser maior que quantitativaAte"* / *"O classificação qualitativa 'X' não existe no domínio …"* | *"No nível 5, a pontuação «De» (9) não pode ser maior que a pontuação «Até» (1)."* / *"A classificação qualitativa «X» não é válida. Valores aceites: …"* | `POST .../escala` |

Ação front: mostrar sempre o `title` e, quando vier, o `detail`.

## 2026-10-29 — Bug report QA de 29/10 (AV-09/11, AV-17, AV-20, AV-23, AV-26, AV-27)

| Mudança | Ação front | Item |
|---|---|---|
| **Definição individual sem período**: `POST .../avaliacoes/objectivos` com `abrangencia = INDIVIDUAL` deixa de exigir `periodicidade`/`periodicidades` (na spec 24/09 o campo está riscado). Sem período, ou com o **tipo** do ciclo (ex.: `"SEMESTRAL"`, o que o campo desactivado mostra), cria todos os períodos do ciclo do ano. A edição tal como o `GET objectivos/{uuid}` a devolve (`periodicidade: null`) já não dá 400 | Campo Periodicidade só de leitura; pode deixar de o enviar | AV-09, AV-11, AV-21 |
| **Meta herdada dos comuns**: numa linha INPS/DIREÇÃO da definição individual sem `meta`, usa-se a meta do mesmo objectivo (`paramId`) nos objectivos comuns do ano (INPS, ou a direção do colaborador). Na edição, meta em branco mantém a gravada. Sem meta em lado nenhum → 400 *"Objectivo N (ABRANGÊNCIA): indique a meta…"* (antes era o erro técnico de coluna obrigatória) | Pode mostrar a meta dos comuns só de leitura nas linhas INPS/DIREÇÃO | AV-17 |
| **Avaliação individual pré-preenchida com os comuns**: `GET .../avaliacoes/{uuid}?periodicidade=X` — nas linhas de objectivo INPS/DIREÇÃO sem medição própria, `realizado`, `avaliacao` e `resultado` vêm do que foi avaliado nos objectivos comuns nesse período. Ao gravar a avaliação passam a ser medição própria | Mostrar os valores (editáveis) | AV-23 |
| **Avaliação/autoavaliação: linha que não existe → 400**: as linhas casam pelo `paramId` (o que o GET devolve) e, sem ele, pelo número de ordem. Uma linha com valores que não casa com nada dá 400 *"Linhas que não pertencem a esta avaliação: Objectivo nº 99… Recarregue a avaliação e volte a gravar."* e nada é gravado (antes respondia "gravada" e não gravava) | Enviar o `paramId` de cada linha; mostrar o `title` do 400 | AV-26 |
| **Lista de avaliações sem os objectivos comuns**: `GET .../avaliacoes` só devolve avaliações de colaboradores (as linhas INPS/DIREÇÃO têm o seu ecrã) | — | AV-27 |
| **Manual de Funções — edição sem cargo**: `PUT .../manual-funcao/{uuid}` sem `cargoId` deixou de dar 400 *"The given id must not be null"* | — | AV-20, AV-05 |
| **Erros de validação dizem o campo** (todos os módulos): `detail` passa de *"não deve ser nulo"* a *"O campo «institId» é obrigatório."* | Mostrar o `detail` | — |

## 2026-09-24 — Lista "Objectivos / Avaliação Comuns"

Spec de referência: `docs/Especificação Tecnica Funcional - AVALIAÇÃO DESEMPENHO_24_09_2026.md`
(imagens em `docs/imagens de avaliacao de desempenho 24_09/`: image13 menu, image15 lista,
image19 formulário). Plano: `docs/plano_objectivos_comuns_24_09.md` *(removido do repo a 22/10; `git show 0e5b2d2a^:docs/plano_objectivos_comuns_24_09.md`)*.

A spec de 24/09 acrescenta o separador **Objectivos / Avaliação Comuns**, com uma lista
por ano. Os objectivos comuns de um ano são várias avaliações sem colaborador (uma do INPS
e uma por direção), por isso os endpoints novos são chaveados por **ano**, e não por `uuid`.

### 1. Lista — `GET avaliacao-desempenho/avaliacoes/objectivos-comuns` (novo)

Query params: `ano` (opcional), `pageNumber` (0), `pageSize` (20).

```json
{
  "content": [
    {
      "ano": 2025,
      "periodos": [
        { "periodicidade": "SEMESTRE1", "descricao": "Semestre 1" },
        { "periodicidade": "SEMESTRE2", "descricao": "Semestre 2" }
      ]
    }
  ],
  "pageNumber": 0, "pageSize": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

- **Linha pai:** um ano com objectivos comuns. Ordem: ano descendente.
- **Filhos (`periodos`):** os períodos **já avaliados**
  (`RH_T_AVD_PERIODICIDADE.PERIODICIDADE`), pela ordem do ciclo. Um ano definido mas ainda
  não avaliado vem com `periodos: []`.

Ações do ecrã:

| Ação | Chamada |
|---|---|
| **+ Novo Objectivo** | `POST .../objectivos` com `abrangencia = INPS` e com `DIRECAO` (ver §4) |
| **Avaliação** (linha do ano) | `GET .../objectivos-comuns/{ano}` → escolher o período → `PUT .../objectivos-comuns/{ano}/avaliacoes/{periodicidade}` |
| **Ver Objectivo / Avaliação** (linha do período) | `GET .../objectivos-comuns/{ano}?periodicidade={periodicidade}` |

### 2. Objectivos do ano — `GET .../objectivos-comuns/{ano}?periodicidade=` (novo)

```json
{
  "ano": 2025,
  "periodicidade": "SEMESTRE1",
  "periodicidadeDescricao": "Semestre 1",
  "instituicao": {
    "uuid": "…", "abrangencia": "INPS", "institId": null, "institNome": null,
    "objectivos": [
      { "id": "uuid-linha", "paramId": 73, "numero": 1, "abrangencia": "INPS",
        "objectivo": "Arrecadar as contribuições…", "kpi": "…", "meta": "95%",
        "ponderacao": 10.00, "realizado": "93%", "avaliacao": 4.00, "resultado": 0.40 }
    ]
  },
  "direcoes": [
    { "uuid": "…", "abrangencia": "DIRECAO", "institId": 12, "institNome": "Direção de Recursos Humanos",
      "objectivos": [ { "...": "mesma forma" } ] }
  ]
}
```

- **Sem `periodicidade`:** as linhas vêm sem `realizado`, `avaliacao` e `resultado`. É o
  que o ecrã mostra ao abrir a "Avaliação", antes de se escolher o período.
- **Com `periodicidade`:** as linhas trazem as medições desse período.
- `resultado` é só de leitura: `ponderacao × avaliacao / 100`.
- `instituicao` vem `null` se o ano só tiver objectivos de direção. As direções vêm
  ordenadas pelo nome.
- `id` de cada linha é o que se envia no PUT (§3).
- **400** se o período não pertencer ao ciclo do ano. **404** se o ano não tiver objectivos comuns.

Pela spec, a **Periodicidade**, a **Ponderação** e o **Realizado** só aparecem no modo
avaliação. No modo definição ("+ Novo Objectivo") não se mostram.

### 3. Avaliar — `PUT .../objectivos-comuns/{ano}/avaliacoes/{periodicidade}` (novo)

```json
{
  "instituicao": [ { "id": "uuid-linha", "realizado": "93%", "avaliacao": 4 } ],
  "direcoes":    [ { "id": "uuid-linha", "realizado": "100%", "avaliacao": 5 } ]
}
```

- Uma só chamada para o botão Guardar, gravada **numa transação**: ou fica tudo gravado,
  ou nada.
- `id` é o `id` da linha devolvido no GET (§2). As linhas de `instituicao` têm de ser INPS e
  as de `direcoes` têm de ser DIRECAO, todas do ano do path.
- As notas são validadas **antes** de qualquer escrita, tal como na avaliação individual: desde 29/10
  (812dd6ee) aceita-se qualquer valor ≥ 0 (já não é o nível de `NIVEIS_AVD`; ver o topo do documento).
- Grava **só** `RH_T_AVD_PERIODICIDADE` (`REFERENCIA = OBJECTIVO`, `TIPO_PROCESSO = AVALIACAO`),
  como diz a spec. Não calcula nota global nem mexe no estado.
- Reenviar o mesmo período substitui os valores.
- Resposta: `SuccessResponse` com `id` = ano.

| Situação | Resposta |
|---|---|
| Período fora do ciclo do ano | 400 |
| Corpo sem linhas | 400 |
| `id` repetido, de outro ano ou no bloco errado | 400 |
| Nota negativa | 400, sem nada gravado |
| Ano sem objectivos comuns | 404 |

### 4. `POST .../objectivos` com `abrangencia = INPS | DIRECAO` — muda

A spec diz que a periodicidade "deve aparecer **somente no momento de avaliação**" e que
"esse registo é somente em avaliação":

```diff
  {
    "ano": 2025,
    "abrangencia": "INPS",
-   "periodicidades": ["SEMESTRE1", "SEMESTRE2"],
    "objectivos": [ ... ]
  }
```

- `periodicidade` e `periodicidades[]` deixam de ser obrigatórios nos comuns e passam a
  ser **ignorados**.
- A definição dos comuns já não cria registos por período. Esses registos nascem na
  avaliação (§3).
- Reenviar um ano já definido continua a não duplicar: devolve o uuid existente com um
  aviso em `alertas`.
- `INDIVIDUAL` **não muda**: continua a exigir o período.
- As listas `competenciasComportamentais`, `competenciasTecnicas` e `atitudesPessoais`
  (e `objectivos`) podem ser omitidas. O formulário dos comuns não tem competências nem
  atitudes. Antes, omiti-las dava **500**; agora são tratadas como vazias.

---

## 2026-09-21 — Refactor SEMESTRE → PERIODICIDADE (breaking)

Spec de referência: `docs/Especificação Tecnica Funcional - AVALIAÇÃO DESEMPENHO_21_09_2026.md`
(HTML navegável em `docs/spec_avaliacao_desempenho_21_09_2026.html` *(removido do repo a 22/10; `git show 0e5b2d2a^:docs/spec_avaliacao_desempenho_21_09_2026.html`)*).
Plano: `docs/plano_refactor_avaliacao_desempenho_21_09.md` *(removido do repo a 22/10; `git show 0e5b2d2a^:docs/plano_refactor_avaliacao_desempenho_21_09.md`)*.

> **Breaking.** O eixo temporal deixa de ser `semestre` (`"1"` | `"2"`) e passa a ser
> `periodicidade`, um código do domínio. O ciclo pode agora ser semestral, trimestral ou anual.

### 1. O modelo novo em duas linhas

```
Avaliacao (um colaborador num ano)
 └─ periodos[]           → um por período do ciclo: notas, entrevista, pareceres
     └─ componentes      → objectivos / competências / atitude pessoal
         └─ medição      → realizado, avaliacao, autoRealizado, autoAvaliacao
```

Antes havia **uma avaliação por semestre**. Agora há **uma avaliação por ano**, com N períodos
dentro. Um `uuid` de avaliação que antes identificava "o 1º semestre do João" passa a
identificar "o ano do João" — o período vai à parte, em `periodicidade`.

### 2. Vocabulário da periodicidade

O domínio `PERIODICIDADE` tem dois níveis. Obtém-se em `api/v1/enums` / nos domínios:

| Nível | Onde | Valores |
|---|---|---|
| **Tipo** do ciclo | `REFERENCIA = 'PERIODICIDADE'` | `SEMESTRAL`, `TRIMESTRAL`, `ANUAL` |
| **Período** concreto | `REFERENCIA = <tipo>` | `SEMESTRE1`/`SEMESTRE2`, `TRIMESTRE1`..`TRIMESTRE4`, `ANUAL` |

O **tipo** escolhe-se uma vez, na parametrização do ano. O **período** é o que se envia em
todas as chamadas de avaliação. O peso de cada período na nota do ano está no domínio
`AVD_PONDERACAO_FINAL` (`SEMESTRE1`/`SEMESTRE2` = 50, `TRIMESTRE1..4` = 25, `ANUAL` = 100).

> Enviar um período que não pertence ao tipo parametrizado no ano dá **400** com a lista
> dos valores aceites.

### 3. Parametrização de componentes — `configuracao/avaliacao-desempenho/componentes`

**Campo novo, obrigatório na criação e edição:**

```diff
  {
    "ano": 2027,
+   "periodicidade": "SEMESTRAL",
    "pesoComportamentais": 50,
    ...
  }
```

**`GET` da lista** ganha filtros e dois campos por linha:

| Novo | Onde | Notas |
|---|---|---|
| `?ano=` `?estado=` | query param | opcionais |
| `periodicidade` | cada linha | o tipo do ciclo |
| `versao` | cada linha | |
| `podeInativar` | cada linha | `false` quando já há objectivos definidos no ano — esconder a ação |

A lista passa a vir ordenada por **ano descendente**.

**Dois endpoints novos:**

| Método | Rota | Corpo | Devolve |
|---|---|---|---|
| `POST` | `.../componentes/{id}/clonar` | `{ "ano": 2027, "periodicidade": "SEMESTRAL" }` | `201` `SuccessResponse` |
| `PATCH` | `.../componentes/{id}/inativar` | — | `200` `SuccessResponse` |

`periodicidade` na clonagem é opcional: em branco herda a da origem. Clonar funciona mesmo
com a origem inativa — é a forma normal de reaproveitar o ano anterior. Inativar dá **409**
se já existirem objectivos definidos no ano.

### 4. Definição de objectivos — `POST avaliacao-desempenho/avaliacoes/objectivos`

```diff
  {
    "ano": 2027,
-   "semestre": "1",
+   "periodicidade": "SEMESTRE1",
+   "abrangencia": "INDIVIDUAL",
    "institId": 12,
    "funUuids": ["..."],
    ...
  }
```

**`abrangencia` é nova** e muda o que é obrigatório:

| `abrangencia` | `funUuids` | `institId` | Resultado |
|---|---|---|---|
| `INPS` | ignorado | ignorado | 1 avaliação comum a toda a instituição |
| `DIRECAO` | ignorado | **obrigatório** | 1 avaliação comum à direção |
| `INDIVIDUAL` (default) | **obrigatório** | herdado | 1 avaliação por colaborador |

Em branco assume `INDIVIDUAL`, que é o comportamento anterior.

**A resposta deixou de ser um `Map`:**

```diff
- { "ids": ["uuid-1", "uuid-2"] }
+ { "sucesso": true, "id": "uuid-1,uuid-2", "mensagem": "...", "alertas": [] }
```

Quando um colaborador já tinha definição nesse ano, ele **não é ignorado em silêncio** como
antes: acrescenta-se o período novo à avaliação existente e o nome aparece em `alertas`.

### 5. Avaliação e autoavaliação

`PUT .../processos-avaliacao/{uuid}` e `PUT .../{uuid}/auto-avaliacao` passam a exigir
`periodicidade` **no corpo** (herdado de `BaseAvaliacaoObjetivo`):

```diff
  {
+   "periodicidade": "SEMESTRE1",
    "objectivos": [ ... ],
    ...
  }
```

Nas linhas de cada componente, as notas **mudaram de tipo e ganharam campos calculados**:

```diff
  {
    "numero": 1,
    "ponderacao": 20,
-   "avaliacao": 4,          // Integer
-   "autoAvaliacao": 3,      // Integer
+   "avaliacao": 4.00,       // BigDecimal
+   "autoAvaliacao": 3.00,   // BigDecimal
+   "resultado": 0.80,       // read-only: avaliacao x ponderacao / 100
+   "autoResultado": 0.60    // read-only
  }
```

`resultado` e `autoResultado` são **só de leitura** — enviá-los não tem efeito.

### 6. Observação geral, parecer e comissão executiva

Os três deixaram de ser do ano e passaram a ser **do período**. Ganham um query param
obrigatório:

```diff
- PUT .../processos-avaliacao/{uuid}/observacao-geral
+ PUT .../processos-avaliacao/{uuid}/observacao-geral?periodicidade=SEMESTRE1
```

Idem para `/parecer-colaborador` e `/comissao-executiva`. O corpo não muda.
Os três passam a devolver `SuccessResponse` em vez de `Map`.

### 7. Detalhe da avaliação — `GET avaliacao-desempenho/avaliacoes/{uuid}`

Novo query param **opcional** `?periodicidade=SEMESTRE1`:

- **com** período — as componentes vêm com as medições desse período, e vem `periodo` preenchido
- **sem** período — as componentes vêm **sem notas** (é o que a definição de objectivos precisa)

```diff
  {
-   "semestre": "1",
+   "periodicidade": "SEMESTRE1",
+   "abrangencia": "INDIVIDUAL",
    "objectivos": [ ... ],
-   "observacaoGeral": { ... },
-   "parecerColaborador": { ... },
-   "comissaoExecutiva": { ... }
+   "periodo": {
+     "uuid": "...",
+     "periodicidade": "SEMESTRE1",
+     "descricao": "Semestre 1",
+     "avaliacaoObjectivo": 3.20,
+     "avaliacaoCompetencia": 1.80,
+     "avaliacaoAtitudePessoal": 0.90,
+     "avaliacaoFinal": 5.90,
+     "avaliacaoQualitativa": "Bom",
+     "estado": "A",
+     "observacaoGeral": { ... },
+     "parecerColaborador": { ... },
+     "comissaoExecutiva": { ... }
+   }
  }
```

`periodo` vem `null` enquanto não houver avaliação lançada nesse período.

### 8. Grelha de avaliação — `GET avaliacao-desempenho/avaliacoes`

Filtro `?semestre=` → `?periodicidade=`. A linha passa a ser **pai/filho**:

```diff
  {
    "uuid": "...",
+   "ano": 2027,
+   "abrangencia": "INDIVIDUAL",
    "nomeColaborador": "...",
    "estado": "P",
-   "semestreNota": "1º Sem: 8.5 / 2º Sem: 7.2",
-   "avaliacaoFinalSemestre1": 8.5,
-   "avaliacaoFinalSemestre2": 7.2,
+   "periodos": [
+     { "uuid": "...", "periodicidade": "SEMESTRE1", "descricao": "Semestre 1",
+       "avaliacaoFinal": 8.50, "avaliacaoQualitativa": "Bom", "estado": "A" },
+     { "uuid": "...", "periodicidade": "SEMESTRE2", "descricao": "Semestre 2",
+       "avaliacaoFinal": 7.20, "avaliacaoQualitativa": "Suficiente", "estado": "A" }
+   ],
    "notaFinal": 7.85,
    "notaFinalQualitativa": "Bom"
  }
```

`periodos` vem pela **ordem cronológica do ciclo** — é a ordem para desdobrar as linhas-filho.
`notaFinal` é a soma dos períodos já pesada por `AVD_PONDERACAO_FINAL`.

**`estado`** deixou de ser "semestre 2 concluído ⇒ C": passa a `C` quando **todos** os períodos
do ciclo têm nota, `P` enquanto faltar algum.

### 9. Grelha de definição — `GET avaliacao-desempenho/avaliacoes/objectivos`

Filtro `?semestre=` → `?periodicidade=`, mais `?abrangencia=` e `?seccaoId=` (Unidade).
Nas linhas, `semestre` → `abrangencia`.

> Esta grelha recebeu mais campos depois da 2.ª bateria — o colaborador, os períodos e o
> estado legível. **Ver §14**, que tem a forma final.

### 10. Avaliação final — `GET avaliacao-desempenho/avaliacoes/{uuid}/avaliacao-final`

Os dois campos fixos de semestre deram lugar a uma lista:

```diff
  {
-   "primeiroSemestre": { "avaliacaoFinal": "8.50", "ponderacao": "50" },
-   "segundoSemestre":  { "avaliacaoFinal": "7.20", "ponderacao": "50" },
+   "periodos": [
+     { "periodicidade": "SEMESTRE1", "descricao": "Semestre 1",
+       "avaliacaoFinal": 8.50, "ponderacao": 50, "contributo": 4.25 },
+     { "periodicidade": "SEMESTRE2", "descricao": "Semestre 2",
+       "avaliacaoFinal": 7.20, "ponderacao": 50, "contributo": 3.60 }
+   ],
    "avaliacaoExpressivaQuantitativa": "7.85",
    "avaliacaoExpressivaQualitativa": "Bom"
  }
```

`avaliacaoFinal` e `ponderacao` passaram de `String` para número. Vêm **sempre todos os
períodos do ciclo**, com `avaliacaoFinal: null` nos que ainda não foram avaliados.

### 11. Resumo do que parte

| O que | Antes | Agora |
|---|---|---|
| Campo temporal | `semestre: "1"\|"2"` | `periodicidade: "SEMESTRE1"...` |
| Respostas de escrita | `Map` (`{"id": ...}`) | `SuccessResponse` |
| Notas das componentes | `Integer` | `BigDecimal` + `resultado` |
| Pareceres/observação | à raiz, por ano | dentro de `periodo`, por período |
| Grelha | colunas fixas de semestre | `periodos[]` pai/filho |
| Avaliação final | `primeiroSemestre`/`segundoSemestre` | `periodos[]` |
| `SemestreDTO` | existia | removido → `PonderacaoPeriodoDTO` |

### 12. Campos acrescentados depois da bateria de testes (21/09)

Ver `docs/bateria_testes_avaliacao_desempenho_21_09.md` *(removido do repo a 22/10; `git show cac2d263^:docs/bateria_testes_avaliacao_desempenho_21_09.md`)*.

**Grelha de componentes** ganha os rótulos legíveis que o ecrã mostra:

```diff
  {
    "periodicidade": "SEMESTRAL",
+   "periodicidadeDescricao": "Semestral",
    "estado": "A",
+   "estadoDescricao": "Ativo"
  }
```

**Detalhe da avaliação** (`GET .../avaliacoes/{uuid}`):

```diff
  {
+   "instituicaoNome": "DRHDO",
+   "seccaoNome": "Unidade de Gestão Administrativa e Logística",
+   "cargoNome": "Coordenador de Unidades e Tesoureiro",
+   "carrPccsNome": "Coordenador",
+   "periodicidadesDefinidas": ["SEMESTRE1", "SEMESTRE2"],
    "objectivos": [
-     { "paramId": null, ... }
+     { "paramId": 73, ... }
    ]
  }
```

- `seccaoNome`, `cargoNome` e `carrPccsNome` estavam declarados como **`Long`** e nunca eram
  preenchidos; passam a `String` com o nome. **Se o vosso cliente tipado os tinha como número,
  isto parte.**
- `periodicidadesDefinidas` diz que períodos já existem, para o ecrã saber que separadores mostrar.
- `paramId` volta a vir preenchido na leitura, para permitir ler → editar → gravar.

**Dois erros mudaram de código:**

| Situação | Antes | Agora |
|---|---|---|
| `PUT .../componentes/{id}` num ano com avaliações | `400` com texto `ORA-02292` | `409` com mensagem explicando que deve clonar |
| `POST .../escala` com intervalos sobrepostos | `200` (gravava) | `400` identificando os intervalos em conflito |

### 13. Campos de multiselect (cobertura da spec)

Três campos do ecrã eram multiselect e a API só aceitava um valor. Todos são **opcionais** —
os singulares continuam a funcionar.

**Definição de objectivos** (`POST .../avaliacoes/objectivos`):

```diff
  {
-   "periodicidade": "SEMESTRE1",
+   "periodicidades": ["SEMESTRE1", "SEMESTRE2"],
-   "institId": 12,
+   "institIds": [12, 15, 20],
    "abrangencia": "DIRECAO"
  }
```

- `periodicidades[]` — define vários períodos numa gravação; cada um cria o seu detalhe.
  Se um deles não pertencer ao ciclo do ano, a chamada toda dá **400**.
- `institIds[]` — só para `abrangencia = DIRECAO`; **cada direção dá origem à sua avaliação**.
  A resposta traz os uuids separados por vírgula em `id`.

**Parametrização de componentes**, em cada linha de objectivo/competência/atitude:

```diff
  {
    "aplicarATodos": false,
-   "cargoId": 8,
+   "cargoIds": [8, 1, 2],
    "ponderacao": 100
  }
```

`RH_T_PARAM_OBJETIVO.CARGO_ID` só guarda um cargo, por isso **cada cargo escolhido gera a sua
própria linha**. Na leitura vêm as N linhas, uma por cargo. Com `aplicarATodos: true`
continua a ser uma só linha com `cargoId: null`.

### 14. Correcções da 2.ª bateria (21/09)

Ver `docs/bateria_testes_avaliacao_desempenho_v2_21_09.md` *(removido do repo a 22/10; `git show cac2d263^:docs/bateria_testes_avaliacao_desempenho_v2_21_09.md`)*.

**Grelha de definição** (`GET .../avaliacoes/objectivos`) — ganha o colaborador, os períodos
e o filtro Unidade que o ecrã tem:

```diff
  {
-   "periodicidade": null,
+   "periodicidades": ["SEMESTRE1", "SEMESTRE2"],
+   "funId": 958926,
+   "funUuid": "...",
+   "nomeColaborador": "Ivanisa Sofia Delgado Silva",
    "estado": "A",
+   "estadoDescricao": "Pendente"
  }
```

Novo query param `?seccaoId=` (filtro **Unidade**), que antes era ignorado.

**As notas passam a ser validadas.** ~~`avaliacao` e `autoAvaliacao` têm de ser um dos níveis
do domínio `NIVEIS_AVD`.~~ **Desde 29/10 (812dd6ee): qualquer valor ≥ 0** (QA AV-15/AV-18). Antes aceitava-se qualquer número — uma nota de `9999` produzia
resultado `1205` e classificação nula.

```json
{ "status": 400,
  "title": "Avaliação inválida em objectivo 1: 9999. Níveis aceites: [1, 2, 3, 4, 5] (domínio NIVEIS_AVD)." }
```

Todas as notas do pedido são validadas **antes** de qualquer escrita, para uma nota inválida
não deixar o período meio gravado.

**Reenviar a definição deixou de duplicar.** Gravar duas vezes os objectivos comuns
(INPS ou DIREÇÃO) criava avaliações repetidas. Agora reutiliza a existente, acrescenta os
períodos que faltarem e devolve o aviso em `alertas`. O comportamento já era este para
INDIVIDUAL.

**O cálculo das competências mudou** — ver §15.

### 15. Cálculo: os pesos comportamental/técnica passam a contar

`PESO_COMPORTAMENTAIS` e `PESO_TECNICA` eram gravados mas nunca entravam na conta. Como as
duas famílias têm ponderações que somam 100% cada, juntas valiam 200% e o resultado do
período saía fora da escala — ficando **sem classificação qualitativa**.

```diff
- competências = Σ(comportamentais) + Σ(técnicas)
+ competências = Σ(comportamentais) × pesoComportamentais% + Σ(técnicas) × pesoTecnica%
```

Exemplo real (pesos 60/40, ponderações globais 40/40/20):

| | Antes | Agora |
|---|---|---|
| Competências | 7.00 | 3.60 |
| **Nota do período** | **5.14** (fora da escala, sem qualitativa) | **3.78** → BOM |

**Se já tiveres notas calculadas, mudam.** As anteriores estavam inflacionadas.

### 16. Aviso quando a nota não cai na escala

A escala é livre e parametrizável, por isso o backend não a impõe. Mas se os intervalos
configurados não cobrirem o resultado calculado, a avaliação ficava gravada **com nota e sem
classificação qualitativa**, com `200 OK` e sem nada a assinalar.

Agora avisa, sem bloquear:

```json
{ "sucesso": true,
  "mensagem": "Avaliação do período SEMESTRE1 gravada.",
  "alertas": ["A nota 3.78 não cai em nenhum escalão da escala configurada, pelo que a avaliação ficou sem classificação qualitativa. Reveja os intervalos em Registar Escala."] }
```

**Mostrem este `alertas` ao utilizador** — é o único sinal de que a escala está mal configurada.

### 17. Enums novos

Expostos pelo enum exposer em `api/v1/enums`:

- `TipoPeriodicidade` — `SEMESTRAL | TRIMESTRAL | ANUAL`
- `AbrangenciaAvaliacao` — `INPS | DIRECAO | INDIVIDUAL`
- `ComponenteAvaliacaoRef` — `OBJECTIVO | COMPETENCIA_COMPORTAMENTAIS | COMPETENCIA_TECNICA | ATITUDE_PESSOAL`
- `TipoProcessoAvaliacao` — `DEFINICAO | AVALIACAO`

---

## Histórico anterior

As entradas anteriores a 2026-09-21 descreviam o modelo por semestre e foram substituídas
por este refactor.
