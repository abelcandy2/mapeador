# Toque Físico

Mapeador Android de teclado e mouse para toques, com interface em português e layout inicial para a tela de 11″ em paisagem. O perfil de Brawl Stars usa o pacote global `com.supercell.brawlstars`. Os marcadores são pontos de partida para calibrar com o HUD do seu aparelho.

O app trabalha com eventos físicos, guarda perfis no dispositivo e usa somente o identificador de pacote dos eventos de janela para escolher o perfil. O serviço não solicita acesso à hierarquia de acessibilidade nem captura de tela. O manifesto não pede acesso à internet. Um toque alternado mantém **um único dedo** pressionado até a próxima entrada física, sem gerar repetição.

O uso pode violar os termos de alguns jogos. Confira os termos antes de ativar. Se houver dúvida, faça a calibração e os testes em um app próprio que aceite toques.

## Build

Abra a pasta do projeto no Android Studio com suporte ao AGP 9.5. Instale **Android SDK Platform 37.2**, **Build-Tools 36.0.0** e, para instalar via USB, **Platform-Tools** no SDK Manager. O projeto usa JDK 17 para o build e gera bytecode JVM 17. O Android mínimo é 10 (API 29). O alvo é Android 17 (API 37).

Pelo terminal, configure `ANDROID_HOME` com o diretório do SDK ou deixe o Android Studio gerar `local.properties`.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

No Windows, use `gradlew.bat`. O primeiro build baixa Gradle e dependências. O APK funciona sem rede. O APK de debug serve para instalação local.

## Ativação e uso

1. Emparelhe ou conecte o teclado e o mouse. Abra **Toque Físico**, leia o aviso e toque em **Ativar acessibilidade**.
2. No Galaxy Tab, abra **Configurações → Acessibilidade → Apps instalados → Toque Físico**. A nomenclatura varia com a One UI. Se o Android bloquear serviços de um APK instalado externamente, consulte a opção **Permitir configurações restritas** nas informações do app e só prossiga se confiar no APK.
3. Abra um app que tenha perfil. O overlay de acessibilidade pertence ao serviço e dispensa a permissão **Aparecer sobre outros apps**. Se o serviço foi ativado com o alvo já aberto, alterne para outro app e reabra o alvo para gerar um evento de janela.
4. Pressione **F7** e arraste pelo centro de cada marcador para movê-lo ou pela borda para redimensioná-lo. Use **Grade** para encaixar posições em incrementos de 5%. Toque em **Prévia** para conferir a opacidade e em **Salvar** para aplicar.
5. No editor, toque em **Calibrar** e indique os cantos superior esquerdo e inferior direito da área jogável. O tamanho original do overlay aparece em **Teste**. Os cantos são salvos por orientação. Em tela dividida ou janela flutuante, repita os dois toques depois de mover ou redimensionar a janela do jogo. O editor ocupa a tela e não recebe os limites internos da janela do jogo.
6. **F8** encerra os toques, libera a captura e oculta os marcadores. Pressione novamente no mesmo app para retomar. Os atalhos de pausa e edição continuam disponíveis nesse app enquanto o mapeamento está pausado. No próprio painel, abra **Teste** para ver os eventos físicos recebidos pela janela e a última latência registrada no serviço.

| Entrada inicial | Ação |
| --- | --- |
| WASD ou setas | Joystick de movimento. Diagonais têm o mesmo raio das direções cardeais |
| Segurar clique direito e mover o mouse | Arrastar a mira. Soltar termina o toque |
| Clique esquerdo ou Espaço | Toque curto de ataque |
| E / Q / R / T | Super / Gadget / Hipercarga / Emotes |
| F7 / F8 | Editar layout / pausar ou retomar |

Se um elemento mudou de lugar no HUD, ajuste o centro correspondente. O círculo externo de **Mira** e o alvo **Ataque** partem do mesmo centro no perfil inicial. Arraste cada um na região do seu próprio anel e confira **Prévia** antes de salvar.

## Etapas da implementação

1. **MVP.** `MapperService` filtra WASD, setas e cliques. `GestureOutput` envia os contatos em conjunto com `dispatchGesture` e continua as trilhas com `continueStroke`. O ciclo só mantém um gesto enquanto há contato ativo. O overlay fica transparente aos toques durante o mapeamento.
2. **Mouse e mapeamento.** A view do overlay pede `requestPointerCapture()` com foco de janela. A posição virtual integra os deltas do mouse e é limitada à área do joystick. Sensibilidade, zona morta e curva são configuráveis. Pressionar e soltar uma entrada inicia e termina o gesto correspondente. A roda do mouse gera impulsos discretos e equivale a um toque curto no modo de segurar.
3. **Perfis e calibração.** As posições são frações da área calibrada. O raio é uma fração do seu menor lado. Rotação e resolução recalculam as posições e os raios conforme a geometria do overlay. A calibração manual cobre aplicativos em janela. O editor permite redimensionar e visualizar as posições por cima do app alvo.
4. **Configuração local.** Compose e Material 3 usam `SettingsViewModel` com coroutines e Flow. `ProfileStore` grava via DataStore. Em **Atalhos**, toque em **Adicionar**, pressione a tecla, combinação ou botão e remova o atalho antigo pelo chip. Combinações duplicadas exibem a ação que já usa a entrada. **Importar JSON** abre um rascunho para revisar e salvar. Salvar um perfil importado substitui o perfil com o mesmo pacote. **Exportar JSON** usa o seletor de arquivos do Android para salvar no destino escolhido.
5. **Diagnóstico e testes.** **Teste** mostra a última tecla ou botão e as coordenadas locais da atividade. O indicador mede o tempo entre o evento e a entrega de `dispatchGesture` ao Android, sem medir a resposta do jogo. `MappingTest` cobre vetores cardeais, diagonais, teclas opostas, curva da mira, conflitos e JSON.

## Limites e teste no tablet

- O Android pode reservar atalhos, enviar botões extras como teclas de navegação ou recusar a captura do mouse em certos modos da One UI e do DeX. Quando isso ocorrer, desative **Capturar ponteiro** no perfil para usar WASD e o ataque por **Espaço**. Na captura relativa, o ponteiro do Android fica oculto.
- `dispatchGesture` usa a fila do sistema. O app pede segmentos de 16 ms, mas a cadência real depende do Android. Toques físicos e outros serviços podem interromper um gesto. Solte os controles e pressione novamente após uma interrupção.
- O pacote vem de eventos de janela. Ao abrir painéis do sistema, trocar de app ou apagar a tela, pode ser necessário voltar ao app alvo para reativar o perfil.
- Valide no Tab A9+ com os periféricos que serão usados. Confira WASD diagonal, mais de um botão simultâneo, mouse e scroll, F7/F8, rotação e calibração em tela dividida. Teste também desconexão do dispositivo e mudança de app com um controle pressionado.

## Baixar o APK pelo GitHub Actions

1. Abra a aba **Actions** do repositório e selecione **Build de APK debug**.
2. Abra uma execução concluída com sucesso para o commit desejado.
3. Na seção **Artifacts**, baixe **toque-fisico-debug** e extraia `app-debug.apk` do ZIP.

Para iniciar uma execução manual, selecione **Run workflow** e escolha a branch.
