# Compilar o Re-play 2.2.6

A versão publicada usa Kotlin, Jetpack Compose, Media3, Room e Hilt. O identificador Android continua sendo `com.redento` para preservar a identidade técnica do aplicativo. A versão 2.2.6 usa o código 37.

## Ambiente

Instale o JDK 17 e as ferramentas de linha de comando do SDK Android. Defina `ANDROID_HOME` e instale os pacotes abaixo. O Gradle Wrapper baixa a versão de Gradle do projeto. Na primeira execução é necessário acesso aos repositórios de dependências.

```sh
sdkmanager 'platforms;android-37.2' 'build-tools;37.0.0'
./gradlew :app:assembleDebug
```

O instalador de desenvolvimento fica em `app/build/outputs/apk/debug/app-debug.apk`. Para gerar um APK de distribuição sem assinatura, use uma das opções abaixo.

| Arquitetura | Comando |
|---|---|
| Universal | `./gradlew :app:assembleRelease` |
| ARM64 | `./gradlew -Parm64Only=true :app:assembleRelease` |
| ARM de 32 bits | `./gradlew -PtargetAbi=armeabi-v7a :app:assembleRelease` |
| Intel de 32 bits | `./gradlew -PtargetAbi=x86 :app:assembleRelease` |
| Intel de 64 bits | `./gradlew -PtargetAbi=x86_64 :app:assembleRelease` |

Copie o arquivo `app/build/outputs/apk/release/app-release-unsigned.apk` antes de compilar outra arquitetura. As variantes usam o mesmo caminho de saída. Para conferir o código e a compilação de desenvolvimento, rode `./gradlew :app:diagnostico` com a propriedade da arquitetura escolhida.

## Assinar uma compilação própria

Crie uma chave própria fora do repositório e guarde uma cópia segura. O exemplo solicita a senha no terminal.

```sh
keytool -genkeypair -keystore "$HOME/minha-chave.p12" -alias app -keyalg RSA -keysize 4096 -validity 15000
TOOLS="$ANDROID_HOME/build-tools/37.0.0"
"$TOOLS/apksigner" sign --ks "$HOME/minha-chave.p12" --ks-key-alias app --out meu-app.apk app/build/outputs/apk/release/app-release-unsigned.apk
"$TOOLS/apksigner" verify --verbose --print-certs meu-app.apk
```

O Android aceita uma atualização quando a assinatura e o pacote são compatíveis e a versão não regride. A chave oficial não é distribuída. Para instalar uma compilação própria em paralelo com a oficial, escolha outro `applicationId` no Gradle. O login opcional do Google exige configuração do cliente OAuth para o pacote e o certificado usados.

**SHA-256 do certificado oficial a partir da versão 2.2.6**

```text
72:A3:FE:56:5B:31:8D:C5:23:A7:73:FB:10:58:45:B3:F3:5E:C2:75:F4:83:02:B3:83:65:49:F7:7D:4F:81:E3
```
