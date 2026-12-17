# FuelFloat

Aplicativo Android nativo em Kotlin que exibe um assistente flutuante para comparar preços de combustível em apps selecionados.

## Requisitos

- JDK 17
- Android SDK instalado
- Android 8.0 (API 26) ou superior

## Compilar

No Windows, execute:

```powershell
.\gradlew.bat assembleDebug
```

O APK de debug será gerado em `app/build/outputs/apk/debug/app-debug.apk`.

## Configuração no aparelho

1. Abra o FuelFloat e conceda a permissão de sobreposição.
2. Ative o serviço FuelFloat nas configurações de Acessibilidade.
3. Em **Selecionar apps**, marque os apps em que o botão flutuante deve aparecer.
4. Abra um app selecionado e toque no botão flutuante para ler a tela e comparar os preços encontrados.

Os preços lidos e os eventos de app monitorado usam a tag `FUEL_PARSER` no Logcat.

## Estrutura

- `MainActivity.kt`: status das permissões e seleção de apps monitorados.
- `FuelCalculatorAccessibilityService.kt`: visibilidade do botão, leitura da árvore de acessibilidade, parser e cálculo.
- `res/layout`: tela principal, botão flutuante e card de resultado.
- `res/xml/accessibility_service_config.xml`: configuração do serviço de acessibilidade.
