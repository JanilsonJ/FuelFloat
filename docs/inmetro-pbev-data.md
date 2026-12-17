# Catálogo PBEV offline

`app/src/main/assets/inmetro_veiculos.json` contém versões flex com consumos válidos de etanol e gasolina na cidade e estrada, derivados das tabelas oficiais PBEV de 2009 a 2026. O campo `ano` representa a edição da tabela; o HB20X da edição 2021 aparece como `2021/2022`, conforme a publicação.

A tabela de 2009 publica valores medidos e valores ajustados entre parênteses; o catálogo usa os ajustados. As edições de 2012 e 2013 em diante mudam a ordem das colunas, respeitada na conversão.

Veículos sem os quatro consumos exigidos pelo catálogo atual não são incluídos. A base é local e pode ser atualizada a partir da [página oficial de tabelas PBEV do Inmetro](https://www.gov.br/inmetro/pt-br/assuntos/regulamentacao/avaliacao-da-conformidade/programa-brasileiro-de-etiquetagem/tabelas-de-eficiencia-energetica/veiculos-automotivos-pbe-veicular/).

`InmetroRepository` valida campos obrigatórios, valores positivos finitos e remove registros duplicados. Falha ao abrir o asset é reportada como erro de inicialização, enquanto registros individuais inválidos são descartados.
