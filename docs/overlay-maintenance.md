# Manutenção das sobreposições

`FuelCalculatorAccessibilityService` é o adaptador Android para eventos de acessibilidade e `WindowManager`. O cálculo e parsing pertencem a `FuelDomain.kt`; mantenha decisões de negócio fora do serviço.

## Layout e tema

O serviço não é uma Activity. Infle `layout_fuel_result.xml` com `ContextThemeWrapper` e `R.style.Theme_TanqueCerto` para aplicar o tema Material. Ao modificar o layout, confira os IDs e tipos usados em `showResultCard()`, inclusive a edição manual de preços, seleção do veículo e fechamento.

## Ciclo de vida e permissões

- Verifique permissão de sobreposição antes de adicionar views e trate falhas do `WindowManager`.
- Remova callbacks e views em `onDestroy()` e ao sair do app monitorado.
- A árvore de acessibilidade só deve ser percorrida depois da ação explícita no widget. Recicle cada nó filho obtido e a raiz conforme o ciclo de vida Android.
- Não registre nomes, textos de tela ou dados pessoais. `FUEL_PARSER` é reservado a diagnósticos locais.
- Para conferir comportamento visual, instale o APK em aparelho/emulador com acessibilidade e sobreposição autorizadas.

## Validação

Execute `.\gradlew.bat testDebugUnitTest` para regras puras e `.\gradlew.bat assembleDebug` para validar integração Android. Mudanças de layout e permissões ainda precisam de conferência em dispositivo.
