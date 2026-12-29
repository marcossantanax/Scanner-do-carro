# Scanner do Carro — Android (Bluetooth clássico)

Aplicativo Android próprio de scanner OBD2, feito para adaptador ELM327
Bluetooth clássico (SPP), por exemplo adaptadores que aparecem como "OBDII".
Páginas web só acessam Bluetooth LE; o aplicativo instalado acessa o
Bluetooth clássico direto.

## O que faz
- Conecta no adaptador já pareado (PIN comum: 1234 ou 0000)
- Inicializa o ELM327 (ATZ, ATE0, ATL0, ATS0, ATH0, ATSP0) e lê o VIN (0902)
- Dados ao vivo: rotação, velocidade, temperatura do motor e do ar, carga,
  acelerador, MAF e tensão da bateria
- Falhas guardadas (03), pendentes (07) e permanentes (0A), decodificadas
- Apagar falhas (04) com confirmação
- Terminal para qualquer comando ELM/OBD

## Limite honesto
OBD padrão lê motor e emissões. Módulos como ABS e airbag podem não responder
sem comandos específicos do fabricante.

## Como gerar o APK
O workflow `.github/workflows/build-apk.yml` compila a cada push e entrega
`app-debug.apk` como artefato da execução e na release `v1.0.0`. Baixar no
celular e instalar (permitir instalação de fontes desconhecidas só para
esse arquivo).

Primeiro teste sugerido: ignição ligada, motor desligado, conectar e
conferir o log de inicialização.
