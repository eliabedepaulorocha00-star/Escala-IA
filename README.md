# EscalaIA — código base

App Android (Kotlin + Jetpack Compose) de escala de imagem e painel de controle. `EscalaIA` é um nome provisório.

## Estado
- `:core` (Kotlin puro): compilado com Kotlin 2.0.21 e testado (17 testes JUnit).
- `cas.frag`: compila em WebGL2 (GLSL ES 3.00). Ainda não está ligado ao app.
- `:app` (Android): compila no GitHub Actions e gera o APK de depuração. **Ainda não foi testado em um aparelho.**
- **Não há modelo de IA no projeto.** Sem ele, a ampliação usa bicúbica + CAS.

## Compilar pelo GitHub
A cada envio, o fluxo em `.github/workflows/build.yml` tenta rodar os testes e gerar o APK. Quando passar, baixe em Actions > execução > Artifacts.

## Abrir e rodar
1. Abra a pasta no Android Studio atual (JDK 17+, Android SDK 37).
2. O Gradle Wrapper não está incluído. Use o do Android Studio ou rode `gradle wrapper` (Gradle compatível com AGP 9.5).
3. Se a sincronização reclamar de versões, ajuste `gradle/libs.versions.toml`.
4. `./gradlew :core:test` roda os testes; `./gradlew :app:installDebug` instala.

## Adicionar o modelo de IA
Arquivo: `app/src/main/assets/models/sr_x2.tflite`
- entrada float32 `[1,128,128,3]` RGB 0..1
- saída float32 `[1,256,256,3]` RGB 0..1
Para outro tamanho ou fator, altere `INPUT_SIZE` e `SCALE` em `LiteRtTileModel.kt`. Confira a licença do modelo.

## Limites desta versão
- Só imagens (vídeo não implementado), até 12 MP de entrada, sRGB 8 bits.
- O lote roda enquanto o processo do app estiver vivo.
- Comandos de Game Mode são apenas copiados; o app não os executa.
