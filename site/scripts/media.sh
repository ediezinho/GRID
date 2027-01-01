#!/usr/bin/env bash
# Prepara os vídeos e imagens do site a partir da gravação do app.
#   ./gradlew :app:testSideloadDebugUnitTest --tests '*SiteMediaTest*' --tests '*ScreensTest*' -Dgrid.site=PASTA -Dgrid.shots=PASTA
#   site/scripts/media.sh PASTA
set -euo pipefail
in=$1; out="$(cd "$(dirname "$0")/.." && pwd)/public/media"; mkdir -p "$out"
# O fim se mistura com o começo por meio segundo, para o vídeo repetir sem salto.
loop() { # nome segundos largura altura crf
  local t=$2 f=0.5
  ffmpeg -loglevel error -y -i "$in/$1.mkv" -filter_complex "[0]split[a][b];[a]trim=$f:$t,setpts=PTS-STARTPTS,fps=30,settb=1/30[x];[b]trim=0:$f,setpts=PTS-STARTPTS,fps=30,settb=1/30[y];[x][y]xfade=duration=$f:offset=$(echo "$t-2*$f" | bc),scale=$3:$4:flags=lanczos:out_color_matrix=bt709,format=yuv420p[v]" \
    -map "[v]" -an -c:v libx264 -preset slow -crf "$5" -tune animation -movflags +faststart -color_primaries bt709 -color_trc bt709 -colorspace bt709 "$out/$1.mp4"
  ffmpeg -loglevel error -y -i "$out/$1.mp4" -frames:v 1 -c:v libwebp -quality 82 "$out/$1.webp"
}
still() { ffmpeg -loglevel error -y -i "$in/$1.png" -vf "scale=$3:-2:flags=lanczos" -frames:v 1 -c:v libwebp -quality "${4:-84}" "$out/$2.webp"; }
loop abertura 12.5 1440 648 27 & loop celular 12.5 480 1040 26 & loop encaixe 12.5 1024 600 25 & wait
loop corrida 9 1024 600 27 & loop mapa 9 1024 600 27 & loop marcha 9 960 234 25 & wait
loop forca 9 800 586 25 & loop consumo 9 800 586 25 & wait
for c in ciano amarelo vermelho azul verde rosa; do for t in escuro claro; do still "cor_${c}_$t" "cor_${c}_$t" 1200; done; done
still auto auto 1000; still 50_story_mapa story_mapa 540; still 53_post_grafico post_grafico 640; still 54_quadrado_cor quadrado_cor 640; still 26_alertas alertas 540; still 41_trajeto_celular trajeto 540; still 40_trajetos trajetos 540
du -ch "$out"/* | sort -h
