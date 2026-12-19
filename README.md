<p align="center">
  <img src="docs/capa.png" width="100%" alt="Re-play • Música e podcasts no seu ritmo">
</p>

<p align="center">
  <a href="https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-arm64-v8a.apk"><img alt="Baixar para Android ARM64" src="https://img.shields.io/badge/Baixar_APK-ARM64-ff9bbb?style=for-the-badge&amp;labelColor=11232f"></a>
  <a href="#downloads"><img alt="Todas as versões para Android 8 ou superior" src="https://img.shields.io/badge/Android-8.0%2B-72e9ec?style=for-the-badge&amp;labelColor=11232f"></a>
  <a href="LICENSE"><img alt="Licença GPLv3" src="https://img.shields.io/badge/Licen%C3%A7a-GPLv3-ffdae6?style=for-the-badge&amp;labelColor=11232f"></a>
</p>

<p align="center">
  <a href="#galeria">Galeria</a> · <a href="#downloads">Downloads</a> · <a href="#atualizar">Atualizar</a> · <a href="CHANGELOG.md">Changelog</a> · <a href="docs/COMPILAR.md">Compilar</a> · <a href="https://github.com/gustavoohdsc-boop/Re-play/issues">Relatar problema</a>
</p>

# Re-play

**Re-play** é um player de música e podcasts para Android. Monte uma fila para a viagem, acompanhe a letra de uma música ou retome um episódio de onde parou. Os mixes, o resumo e a retrospectiva distinguem música de podcast.

### Novidades da versão 2.2.7

Os mixes agora acompanham os artistas que você ouve, mesmo quando as músicas não têm gênero identificado. Você também pode controlar o aleatório e a repetição pela notificação. Ao escolher uma faixa no meio da playlist, as anteriores continuam na fila.

[Ver todas as novidades e correções no changelog](CHANGELOG.md)

<a id="galeria"></a>
## Por dentro do app

| Player | Podcasts | Retrospectiva |
|:---:|:---:|:---:|
| [![Player do Re-play com vinil e controles de reprodução](docs/telas/player.png)](docs/telas/player.png) | [![Retomada e biblioteca de podcasts](docs/telas/episodios.png)](docs/telas/episodios.png) | [![Programa mais ouvido no ano](docs/telas/programa.png)](docs/telas/programa.png) |

| Início | Biblioteca | Perfil |
|:---:|:---:|:---:|
| [![Início e mixes do Re-play](docs/telas/inicio.png)](docs/telas/inicio.png) | [![Músicas armazenadas no aparelho](docs/telas/biblioteca.png)](docs/telas/biblioteca.png) | [![Seleção do tema Rosa](docs/telas/perfil.png)](docs/telas/perfil.png) |

*Capturas do aplicativo em emulador Android com uma coleção fictícia. Toque para ampliar.*

### Para ouvir música

- Troque entre capa e vinil, acompanhe letras sincronizadas e ajuste o equalizador.
- Pesquise e reorganize a fila. Adicione a próxima faixa sem perder a sequência.
- Crie playlists, favorite músicas e filtre o conteúdo disponível offline.

### Para acompanhar podcasts

- Procure programas, pesquise episódios e ordene os mais curtos primeiro.
- Volte 15 segundos, avance 30 e escolha a velocidade de reprodução.
- Use **Continuar ouvindo** ou programe o timer para pausar ao fim do episódio.

### Para deixar do seu jeito

- Escolha os temas Claro, Escuro, Rosa, Sistema, OLED ou Material You em aparelhos compatíveis.
- Reduza o movimento das animações pelo Perfil.
- Consulte seus hábitos de escuta e compartilhe os cartões da retrospectiva.

<a id="downloads"></a>
## Downloads

**Versão 2.2.7** · Android 8.0 ou mais recente. Escolha apenas um APK.

| Seu aparelho | Instalador |
|---|---|
| **POCO X7 Pro** e a maioria dos celulares recentes | [ARM64 · arm64-v8a](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-arm64-v8a.apk) |
| Celulares ARM de 32 bits | [ARM · armeabi-v7a](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-armeabi-v7a.apk) |
| Emuladores e aparelhos Intel de 64 bits | [x86_64](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-x86_64.apk) |
| Emuladores e aparelhos Intel de 32 bits | [x86](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-x86.apk) |
| Não sabe qual escolher? | [Universal · inclui as quatro arquiteturas](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/Re-play-2.2.7-universal.apk) |

Baixe o arquivo no aparelho, abra-o e confirme a instalação no Android. Os [códigos de verificação SHA-256](https://github.com/gustavoohdsc-boop/Re-play/releases/download/v2.2.7/SHA256SUMS.txt) acompanham os instaladores.

<a id="atualizar"></a>
## Atualizações

Abra **Perfil → Verificar atualizações**. Se houver uma nova versão, toque em **Ver lançamentos**, baixe o APK compatível, abra-o e confirme **Atualizar**. O Android preserva os dados nas atualizações assinadas com o mesmo certificado. O app não instala arquivos em segundo plano.

## Dados e serviços

O histórico e as preferências ficam no aparelho. A busca, a reprodução online, as letras, o login opcional e a consulta de atualizações dependem de serviços externos. A disponibilidade de cada fonte pode mudar. A seleção diária com IA é opcional, usa a chave configurada pelo usuário e pode gerar cobranças do provedor. [Saiba o que é enviado](docs/PRIVACIDADE.md).

Use o app apenas com conteúdo que você tenha autorização para acessar e baixar. O projeto é independente dos serviços citados.

## Desenvolvimento e licença

Projeto de [gustavoohdsc-boop](https://github.com/gustavoohdsc-boop)A concepção, as prioridades e a direção visual são humanas. **A inteligência artificial teve participação parcial**: ajudou em partes da implementação, do design, dos testes e da documentação, sempre sob orientação e revisão do responsável pelo projeto.

O repositório reúne o código das versões publicadas. Consulte as [instruções de compilação](docs/COMPILAR.md), a [licença GPLv3](LICENSE) e os [créditos e fontes das dependências](docs/CREDITOS.md).
