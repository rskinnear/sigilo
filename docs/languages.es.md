# Idiomas

[In English](languages.md)

Sigilo trae español e inglés. Se pueden agregar más desde un archivo, sin esperar una versión nueva de la app.

## Agregar uno

1. Descargar el archivo en el teléfono.
2. En los ajustes de Sigilo, en *Idiomas*, tocar *Agregar un idioma desde un archivo* y elegirlo.

La app no tiene permiso de internet, así que no puede descargar el archivo: lo hace el navegador. Para elegirlo se abre la ventana
de Android, que le da a Sigilo ese archivo y ninguno más.

| Idioma | Archivo | Al tocar: corrige de las mal escritas | Al deslizar: bien a la primera |
| --- | --- | --- | --- |
| Alemán | [de.sigilo](https://github.com/rskinnear/sigilo/raw/main/languages/de.sigilo) (1,3 MB) | 92,4% | 91,6% |
| Portugués (Brasil) | [pt.sigilo](https://github.com/rskinnear/sigilo/raw/main/languages/pt.sigilo) (0,9 MB) | 90,5% | 91,3% |

Medido con escritura **simulada**, con español e inglés activos al mismo tiempo. Todavía nadie los usó para escribir a diario.

Entiende hasta tres idiomas a la vez. El principal decide las teclas y gana en un empate. Las letras con marcas de los otros salen
al mantener presionada una tecla; si la ñ, la ç o la ß no tienen tecla propia, se ven en la esquina de la que las tiene. Un tercer
idioma le cuesta poco al español: corrige el 89,4% de las palabras mal escritas con alemán activo, el 88,7% con portugués y el 89,8%
sin ninguno.

## Cualquier otro idioma

También sirve una lista simple: un `.txt` con una palabra por línea, las más comunes primero, y cuántas veces apareció si se sabe.
[FrequencyWords](https://github.com/hermitdave/FrequencyWords/tree/master/content/2018) las tiene para unos sesenta idiomas: para
francés, `fr/fr_50k.txt`. El nombre del archivo tiene que empezar con el código del idioma.

Va a andar peor que los archivos de arriba. Una lista trae nombres y errores, y no dice qué palabra suele seguir a cuál. Con una así,
el alemán corrigió el 89,0% de las palabras mal escritas en vez del 92,8%, y acertó el 85,8% de los trazos en vez del 92,2%.

El idioma necesita un alfabeto que estas teclas puedan escribir, con o sin tildes. Por ahora rechaza griego, ruso o árabe: el motor
podría leerlos, pero la app no tiene teclas para ellos. El chino o el japonés necesitarían otro motor.

## Hacer uno bueno

Hacen falta una lista de palabras por frecuencia, un diccionario ortográfico de Hunspell y frases de ejemplo. Para muchos idiomas son
públicos.

1. Agregar el idioma a `LANGS` en [tools/build_data.py](../tools/build_data.py), junto a alemán y portugués, y sus fuentes a
   [tools/get_data.sh](../tools/get_data.sh).
2. `python3 -I tools/build_data.py fr` escribe `languages/fr.sigilo` y aparta algunas frases para medirlo.
3. `./dev eval taps:fr:fr swipes:fr:fr+es+en` lo mide, solo o con otros.

También hay que agregar sus créditos y licencias: van dentro del archivo y en [NOTICE.md](../NOTICE.md).

Un archivo `.sigilo` es un ZIP con tres archivos de texto. La app los revisa antes de guardarlos.

| Archivo | Cada línea |
| --- | --- |
| `language.txt` | `format=1`, `code=de`, `name=Deutsch`, `rows=qwertzuiopü asdfghjklöä yxcvbnm`, `credits=…` |
| `words.txt` | Una palabra y su costo, −100·ln de qué tan seguido aparece, las más comunes primero |
| `pairs.txt` | Una palabra, cuántas veces se vio, y qué la siguió con cuántas veces: `12 340 5:60 81:22`. Las palabras son números de línea de `words.txt`, desde 0, y −1 es el comienzo de una frase |
