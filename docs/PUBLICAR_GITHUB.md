# Como publicar a Cruze Launcher no GitHub e gerar atualizações

Repositório configurado como padrão no aplicativo:

`https://github.com/Vagner421/Cruze.git` (`Vagner421/Cruze`)

## 1. Enviar o código pelo AI Studio

1. Clique no botão **GitHub** no chat ou na barra superior do Google AI Studio.
2. Autorize sua conta do GitHub, se ainda não estiver conectada.
3. Selecione o repositório **`Vagner421/Cruze`** (branch `main`).
4. Confirme o envio (**Push** / sincronizar).

## 2. Lançar uma nova versão (geração automática do APK)

Sempre que quiser disponibilizar uma atualização para a central multimídia:

1. Aumente `versionCode` e `versionName` em `app/build.gradle.kts` (por exemplo: `versionCode = 3` e `versionName = "2.1"`).
2. Envie essa alteração para o GitHub pelo botão **GitHub** do AI Studio.
3. No GitHub, abra **Releases → Draft a new release** (ou **Create a new release**).
4. Em **Choose a tag**, digite a tag da versão (ex.: **`2.1`** ou **`v2.1`**) e clique em **Create new tag on publish**.
5. Preencha o título/notas (opcional) e clique em **Publish release**.
6. Aguarde a execução do fluxo **Android APK Release** na aba **Actions**. Quando terminar, o arquivo `cruze-launcher-2.1.apk` estará anexado automaticamente à Release.

> **Dica:** Você também pode disparar a compilação manualmente em **Actions → Android APK Release → Run workflow** (informando `tag_name`, como `2.1`, para anexar o APK direto a uma Release já existente).
>
> **Draft vs Pre-release:** Rascunhos (*Drafts*) **não** aparecem na API pública do GitHub. Para que o app encontre a versão, clique em **Publish release** (mesmo se marcar **Set as a pre-release** — o aplicativo aceita Pre-releases publicadas e exibe um selo indicador).

## 3. Atualizar na central multimídia

1. Abra a Cruze Launcher no carro.
2. Vá em **Configurações → Sistema**.
3. O campo do repositório já estará preenchido com **`Vagner421/Cruze`**.
4. Toque em **Verificar atualização** (a verificação é sempre manual, sem consumo em segundo plano).
5. Se houver uma nova versão, toque em **Baixar e instalar** e confirme no instalador do Android.

## Observação sobre assinatura do APK

O Android exige que a atualização tenha a **mesma assinatura** do aplicativo já instalado. No GitHub Actions, o fluxo tenta usar a chave nesta ordem:

1. Secret **`DEBUG_KEYSTORE_BASE64`** (em **Settings → Secrets and variables → Actions** — recomendado para que todas as Releases futuras atualizem por cima sem precisar reinstalar).
2. Arquivo `debug.keystore.base64` na raiz do repositório, caso esteja presente.
3. Geração automática de uma chave temporária de debug (permite gerar o APK imediatamente, mas não atualiza por cima de uma instalação assinada com outra chave).

Se no futuro você decidir usar uma chave privada própria de produção (`release`), configure-a nos *Secrets* do GitHub e saiba que será necessário desinstalar uma única vez a versão de depuração antes de migrar.
