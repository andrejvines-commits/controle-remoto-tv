# Controle Remoto TV

[Baixar APK da versão 1.0.3](https://github.com/andrejvines-commits/controle-remoto-tv/releases/tag/v1.0.3)

## Procurar aparelhos

Na seção **TVs encontradas**, toque em **Procurar aparelhos**. O aplicativo verifica a subrede Wi-Fi atual, encontra o receiver ativo e lista cada aparelho identificado. Toque no aparelho desejado para iniciar o pareamento por PIN.

Aplicativo Android nativo em Kotlin e Jetpack Compose para controlar esta app em celular/tablet Android e em Android TV.

## Recursos

- Interface responsiva em retrato e paisagem
- D-pad, OK, voltar, início, menu e volume
- Controles de reprodução
- Touchpad com movimento, clique, arraste e scroll
- Digitação de texto na TV
- Descoberta Wi-Fi na rede local
- Pareamento por PIN e tokens aleatórios
- Reconexão automática
- Bluetooth Classic opcional para o receiver deste aplicativo
- Atualização direta pelas GitHub Releases

## Importante sobre Bluetooth

Um aplicativo normal não pode emular um HID físico para controlar toda a Android TV sem APIs privilegiadas ou acesso especial do sistema. Nesta versão, o Bluetooth controla apenas o aplicativo instalado na própria TV.

## Instalação

Instale o APK da última Release no celular e na TV TCL P7I. Na TV, mantenha o app aberto; na tela aparecerá o PIN de pareamento.

O celular e a TV devem estar na mesma rede Wi-Fi. Descubra a TV, informe o endereço ou use a busca automática. Digite o PIN exibido na TV.

## Segurança

- Nenhuma credencial IPTV é enviada
- Comandos são JSON, com protocolo e tamanho validados
- Conexões locais são limitadas à rede privada
- PIN expira em dois minutos
- Tokens são armazenados criptografados no celular
- Células pareadas podem ser revogadas pela tela da TV
