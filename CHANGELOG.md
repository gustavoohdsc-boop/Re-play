# Histórico de versões

## Próxima versão

### Visual

- **Rosa, azul-céu e laranja.** O rosa de cerejeira marca o que está ativo, tocando ou curtido. O azul fica com as informações de apoio e o laranja aparece pouco. O modo escuro usa fundo quase preto. A letra sincronizada, os gêneros e a retrospectiva seguem a mesma paleta.
- **Telas mais diretas.** Saíram a foto de abertura, os degradês decorativos, os discos de enfeite e os cartões dentro de cartões. As capas ocupam esse espaço. Títulos em Archivo, alinhados com o conteúdo.
- **Ícone adaptável**, com versão monocromática para os ícones temáticos do Android 13 ou superior.

### Novidades

- Renomeie playlists criadas no app e crie uma nova direto do menu da música.
- Ordene uma playlist por título, artista ou duração sem alterar a ordem salva.
- Toque ou embaralhe todas as Curtidas e Baixadas de uma vez.
- Desfaça a remoção de uma música da playlist.
- Curta a música atual pelo mini-player.
- Os gêneros da Busca mostram a capa de uma música que você ouviu ou curtiu naquele estilo.
- Apague o histórico de buscas. Toque na capa do player para alternar entre vinil e capa.

### Correções

- Backups com um mix pessoal curtido voltaram a ser aceitos na restauração.
- As curtidas mais recentes aparecem primeiro, e a ordem é mantida ao restaurar um backup.
- O cartão do Início mostra pausa quando a música dele está tocando, e a faixa atual ganha destaque nos Recentes.
- O app avisa quando a música já está na playlist, em vez de dizer que foi adicionada.
- Arrastar uma música na fila agora move a linha na tela e respeita a altura real de cada item.
- Os atalhos do player não ficam mais cortados em telas baixas.
- O tema escolhido vale desde a abertura, sem piscar.
- As playlists não mostram mais “0 músicas” enquanto carregam.
- A prévia da retrospectiva por gênero é igual à imagem compartilhada.

## [2.2.7](https://github.com/gustavoohdsc-boop/Re-play/releases/tag/v2.2.7) · 19 de dezembro de 2026

### Novidades

- **Mixes de artistas e gêneros.** A seção “Pelo que você ouve” no Início e na Busca mostra até seis sugestões. O Re-play considera as músicas ouvidas por pelo menos 30 segundos nos últimos 28 dias e as curtidas. As reproduções mais recentes têm mais peso. Podcasts ficam fora dessa seleção.
- **Controles na notificação.** Ative ou desative o aleatório e alterne entre repetir uma faixa, repetir a fila e desligar a repetição. Os ícones acompanham o player. O Android e o fabricante determinam a posição e a visibilidade dos botões.
- **Duas playlists pessoais.** “Não sai do seu fone” reúne músicas que você repetiu nos últimos 28 dias. “Quanto tempo!” recupera faixas do seu gosto que ficaram pelo menos 28 dias sem tocar. Elas aparecem quando há histórico suficiente.
- **Animações.** Os cartões de mix entram suavemente e o vinil gira por um instante. O resumo e a retrospectiva ganharam transições nos rankings e destaque para o dia de maior escuta. A opção de reduzir movimento continua disponível.

### Correções

- **Mixes que pareciam fixos.** Antes, poucas músicas com gênero identificado podiam manter Funk e Trap em destaque por meses. Agora as faixas sem gênero também contam pelo artista. Os mixes de artistas salvos continuam acessíveis quando saem dos destaques.
- **Faixas anteriores.** Ao começar no meio de uma playlist, a fila mantém as músicas que vêm antes da escolhida. Use **Anterior** para voltar a elas.
- **Fim da playlist.** Com a repetição da fila ligada, a última música volta à primeira. A repetição de uma única faixa continua disponível.
- **Aleatório.** Cada rodada percorre todas as posições da playlist, inclusive quando há entradas duplicadas. Se houver alternativas, a rodada seguinte começa com uma faixa diferente da última tocada e da abertura anterior.
- **Downloads.** O app confere o espaço disponível, identifica corretamente a transferência ao cancelar e distingue arquivos em espera dos que estão baixando.
- **Capas e busca.** O player prioriza imagens de maior resolução quando disponíveis. A limpeza do cache também descarta resultados de busca guardados em memória.
- **APK universal.** Inclui ARM64, ARM de 32 bits, x86 e x86_64.

### Desempenho

- Buscas repetidas podem reutilizar resultados recentes. A busca de letras e a troca de abas exigem menos trabalho.
- A Biblioteca mantém a tela pronta por até 30 segundos para facilitar o retorno. A Busca carrega as linhas de gêneros conforme aparecem.

### Atualização

A versão 2.2.7 usa o código 40 e mantém o pacote e a assinatura da versão 2.2.6. Baixe [um APK compatível](https://github.com/gustavoohdsc-boop/Re-play/releases/tag/v2.2.7), abra o arquivo e toque em **Atualizar**. Não é necessário desinstalar o app.

## [2.2.6](https://github.com/gustavoohdsc-boop/Re-play/releases/tag/v2.2.6) · 13 de dezembro de 2026

Primeira versão pública do Re-play para Android, com reprodução de músicas e podcasts, downloads, letras, resumo e retrospectiva.
