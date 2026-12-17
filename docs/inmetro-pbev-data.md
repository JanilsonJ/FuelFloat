# Catálogo PBEV offline

`app/src/main/assets/inmetro_veiculos.json` contém versões Flex com leituras válidas de etanol e gasolina para cidade e estrada, extraídas das tabelas oficiais PBEV de 2009 a 2026. O campo `ano` identifica a edição da tabela; o HB20X da edição 2021 é identificado como `2021/2022`, conforme a designação de modelo usada nessa publicação.

A tabela de 2009 publica valores medidos e valores ajustados entre parênteses. O catálogo usa os valores ajustados. As edições de 2012 e 2013 em diante mudam a ordem das colunas de consumo, respeitada na conversão.

Veículos somente a gasolina, somente a diesel e elétricos não têm os quatro consumos exigidos pelo modelo atual e não são incluídos. A base é local e pode ser atualizada a partir da [página de tabelas PBEV do Inmetro](https://www.gov.br/inmetro/pt-br/assuntos/regulamentacao/avaliacao-da-conformidade/programa-brasileiro-de-etiquetagem/tabelas-de-eficiencia-energetica/veiculos-automotivos-pbe-veicular/).
