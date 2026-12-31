#!/bin/sh
# Atualiza as telas da apresentação do app: rode os testes intro* com -Dgrid.shots=PASTA e depois: sh site/scripts/intro.sh PASTA
set -e; cd "$(dirname "$0")/../.."
for f in painel trajeto corrida card; do ffmpeg -loglevel error -y -i "$1/intro_$f.png" -vf "crop=iw:ih*0.86:0:0,scale=640:-2" -c:v libwebp -quality 82 "app/src/main/res/drawable-nodpi/intro_$f.webp"; done
