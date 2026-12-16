# Tech Fix Display Test

Projeto Android (Kotlin, minSdk 26, sem bibliotecas de terceiros, sem permissões, offline).

## Como gerar o APK
**Opção A — Android Studio:** File > Open nesta pasta > Build > Build APK(s) (variante *release*).
Saída: `app/build/outputs/apk/release/app-release.apk`.

**Opção B — GitHub (sem instalar nada):** envie esta pasta para um repositório GitHub. A aba *Actions* roda
o workflow "Build APK" e disponibiliza o `.apk` como artefato.

**Opção C — linha de comando:** com JDK 17 e Android SDK (platform 36): `gradle :app:assembleRelease`.

O release usa a chave de debug para permitir instalação direta (Bluetooth/cabo). Para a Google Play,
crie sua chave de upload e gere o AAB (`gradle :app:bundleRelease`).

## Uso
1. Escolha a duração (1 h a 48 h ou Infinito) e conecte o carregador; "INICIAR TESTE" é habilitado e pede confirmação.
2. Degradê contínuo: branco > vermelho > amarelo > verde > ciano > azul > magenta > preto > branco, ciclo de 60 s (`Cfg.CICLO_COR_MS`).
3. Encerrar: segurar 3 s o canto superior esquerdo e confirmar. Voltar/toques não encerram.
4. Carregador desconectado: pausa e contagem parada; reconecta e retoma. Só conta tempo com app em primeiro plano.
5. Dados em `filesDir/sessions/*.log` (gravados a cada 5 s). Sessão não finalizada é oferecida para retomada ao abrir o app.
6. Resultado: compartilhar TXT ou salvar CSV.

## Novidades v1.1 (inclui duração, início sem carregador, mapa de toques, vibração/som)
- Iniciar sem carregador: o botão fica esmaecido, mas pode ser tocado. Aparece um aviso e, se confirmado, o teste roda sem pausa por carregador. O relatório registra o modo, o nível de bateria a cada 60 s e avisa se a sessão terminou sem ser finalizada (possível desligamento).
- Mapa de toques: no resultado, botão "VER MAPA DE TOQUES" (zoom por pinça, arrastar, toque duplo reinicia).
- Vibração longa (`Cfg.VIBRACAO_MS`, 1 s) a cada novo toque registrado. Única permissão do app: VIBRATE.

## v1.1 (cont.) — alerta de toque conforme o modo do aparelho
- Toque normal (campainha ligada e sem Não Perturbe): 3 bipes agudos (2800 Hz) gerados pelo app, em volume de alarme (elevado ao máximo durante o teste e restaurado ao sair).
- Silencioso, Vibrar ou Não Perturbe: vibração longa de 1 s.

## v1.2 — encerrar com o gesto L
- Durante o teste, desenhe um "L" (traço para baixo, depois para a direita, sem soltar o dedo) em qualquer parte da tela para encerrar na hora.
- Os toques do L não entram no relatório (fica só uma nota). Qualquer outro traço continua sendo registrado, e o alerta (som/vibração) dispara quando o dedo é solto.
- Continua valendo segurar o canto superior esquerdo por 3 s.

## v1.3 — confirmação do L
- O L precisa ter cada traço com pelo menos 30% do menor lado da tela (`Cfg.L_MIN_FRAC`).
- Ao reconhecer o L, aparece "Finalizar o teste?". OK encerra. Sem resposta em 10 s (`Cfg.L_CONFIRMA_MS`) a janela fecha e o teste continua; nesse caso o traço é registrado como toque, com alerta de som/vibração.

## v1.4 — degradê e L tolerante
- Fim da troca discreta de cores: a tela faz um degradê suave por branco, espectro (RGB e intermediárias) e preto, em ciclo de 60 s.
- O L agora aceita traços menores (15% do menor lado da tela, `Cfg.L_MIN_FRAC`), inclinados, com canto arredondado ou com alguns pontos antes de fechar o ângulo (entre ~50° e ~130°). A confirmação de 10 s continua.

## v1.5 — degradê na taxa máxima da tela
- A cor é atualizada a cada quadro (Choreographer), e o app pede ao Android o modo de tela com a maior taxa (60/90/120 Hz). A faixa de status mostra os quadros/s medidos e a taxa da tela.

## Verificador de atualização
Ao abrir o app, ele consulta a última *Release* do GitHub (`Cfg.GITHUB_REPO`, formato `dono/repositorio`; o repositório precisa ser público).
Se a versão da Release for maior que a instalada, aparece o aviso "Atualização disponível" com botão Baixar (abre o APK no navegador).
Para publicar uma atualização: aumente `versionName`/`versionCode` em `app/build.gradle.kts`, faça commit/push e crie a tag
(`git tag v1.7 && git push origin v1.7`); o workflow gera a Release com o APK anexado. Permissão adicional: INTERNET.
