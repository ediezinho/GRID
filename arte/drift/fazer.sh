#!/bin/bash
# Refaz o fundo "Drift na serra": desenha a cena em 3D quadro a quadro e monta o vídeo e a imagem parada do app.
# Precisa de node com playwright, ffmpeg e python3. Uso: bash arte/drift/fazer.sh
set -e; cd "$(dirname "$0")"; RES=../../app/src/main/res
npm i --no-save three@0.170.0; python3 -m http.server 4410 >/dev/null 2>&1 & WEB=$!; trap 'kill $WEB' EXIT; sleep 1
for k in 0 1 2 3; do node rend.js quadros 7 $((k*54))-$((k*54+53)) & P[$k]=$!; done; wait ${P[@]}
# O loop começa no quadro 22, com os dois carros à vista: ele é a imagem parada.
mkdir -p ordem; i=0; for n in $(seq 22 215) $(seq 0 21); do ln -sf ../quadros/$(printf %04d $n).png ordem/$(printf %04d $i).png; i=$((i+1)); done
ffmpeg -v error -y -framerate 24 -i ordem/%04d.png -vf "scale=720:432:flags=lanczos,hqdn3d=2:2:4:4,format=yuv420p" -c:v libx264 -profile:v main -level 3.1 -bf 0 -refs 2 -g 216 -keyint_min 216 -sc_threshold 0 -preset veryslow -crf 26 -an -movflags +faststart $RES/raw/card_drift.mp4
ffmpeg -v error -y -i ordem/0000.png -vf scale=1080:-2 -c:v libwebp -quality 82 $RES/drawable-nodpi/card_drift.webp
