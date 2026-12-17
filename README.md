# TanqueCerto

Aplicativo Android nativo que compara preços de combustíveis a partir do texto visível em apps escolhidos. O usuário seleciona um veículo e o consumo (com dados PBEV offline ou cadastro manual); ao tocar no widget, o TanqueCerto lê a tela sob demanda, permite revisar os valores e estima qual combustível oferece menor custo considerando o consumo informado.

## Requisitos

- JDK 17
- Android SDK instalado
- Android 8.0 (API 26) ou superior

## Compilar e validar

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

O APK de debug fica em `app/build/outputs/apk/debug/app-debug.apk`.

## Configuração no aparelho

1. Conceda permissão para exibir sobre outros apps.
2. Ative TanqueCerto em Configurações de Acessibilidade.
3. Escolha os apps em que o widget pode aparecer.
4. Selecione ou cadastre um veículo e calibre os consumos, se necessário.
5. Abra um app selecionado e toque no widget para comparar os preços visíveis.

A leitura de tela acontece somente após o toque no widget. O app mantém os dados no aparelho e não requer internet. Para diagnóstico local use `adb logcat -s FUEL_PARSER`.

## Arquitetura

O projeto é um único módulo Android, organizado por responsabilidades dentro do namespace `com.tanquecerto.app`:

- `MainActivity`: coordena a tela, permissões e seleção de apps/veículos.
- `FuelCalculatorAccessibilityService`: integra eventos de acessibilidade e gerencia as sobreposições.
- `FuelDomain`: modelos, validação de consumo, parser de texto e regra de recomendação sem dependências Android.
- `VehicleStore`: persistência local de veículos usando `SharedPreferences`.
- `InmetroRepository` e `VehicleData`: leitura e consulta do catálogo PBEV incluído em `assets`.
- `res/layout`, `res/drawable` e `res/values`: apresentação e recursos Android.
- `app/src/test`: testes JVM das regras de cálculo e parsing.

Detalhes de manutenção do widget estão em [docs/overlay-maintenance.md](docs/overlay-maintenance.md), e a origem/formato do catálogo em [docs/inmetro-pbev-data.md](docs/inmetro-pbev-data.md).
