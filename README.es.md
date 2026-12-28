<img src="docs/icon.svg" width="72" alt="">

# Sigilo

Un teclado para Android que corrige, entiende deslizamientos y aprende cómo se escribe, y que no tiene cómo enviar nada
de eso: no pide el permiso de internet. Español e inglés a la vez.

[Read in English](README.md) · [**Descargar el APK**](https://github.com/rskinnear/sigilo/releases/latest)

![El teclado en colores claros, sus emojis y el teclado en colores oscuros](docs/screenshots.png)

## Qué hace

- **Tocar o deslizar** en español e inglés a la vez, sin cambiar de idioma: "voy a hacer el deploy de la app".
- **Corrige** según dónde cayó el dedo, no solo qué tecla tocó. Borrar justo después de una corrección devuelve lo que se
  había escrito.
- **Aprende solo con permiso.** Viene apagado. Se puede ver cada palabra aprendida, olvidar una o borrar todo.
- **Sabe callarse.** En contraseñas no sugiere, no corrige y no aprende. En ventanas privadas, direcciones y correos no aprende.
  Si una app pide no dar sugerencias, no las da, salvo en los navegadores: lo piden en la barra de direcciones y en casi todos
  los buscadores, así que ahí Sigilo ofrece palabras, pero no corrige ni aprende.
- **Más idiomas desde un archivo.** Alemán y portugués están listos, y también sirve una lista simple de palabras:
  [cómo agregarlos](docs/languages.es.md). Entiende hasta tres a la vez.
- **GIF del propio teléfono.** Se agregan en los ajustes, sueltos o en un ZIP. Aparecen junto a los emojis, los últimos usados
  primero, y se buscan por nombre. Se pueden enviar en las apps que reciben imágenes de un teclado. Tienen que ser archivos
  `.gif`: los que guarda WhatsApp son videos.
- Emojis con tonos de piel, tildes y símbolos al mantener las teclas, fila de números, tres alturas, claro y oscuro.

Deslizar sobre la barra espaciadora mueve el cursor. Mantenerla cambia de teclado. Mantener la barra de sugerencias abre los
ajustes.

## Instalarlo

1. Descargar el `.apk` de [la última versión](https://github.com/rskinnear/sigilo/releases/latest) en el teléfono y abrirlo.
   Sirve desde Android 8. Va a pedir permiso para instalar desde el navegador.
2. Abrir Sigilo y seguir los dos pasos: activarlo y elegirlo como teclado.

Android advierte que cualquier teclado podría recopilar lo que se escribe. Es cierto para los teclados en general, y la sección que
sigue explica cómo comprobar este. Conviene dejar otro teclado instalado, al menos al principio.

No se actualiza solo: la app no puede buscar versiones nuevas. Para enterarse, se pueden seguir las versiones de este repositorio.

## Privacidad, y cómo comprobarla

```mermaid
flowchart LR
    tu([El dedo]) --> teclas
    subgraph telefono [El teléfono]
        subgraph sigilo [Sigilo, sin permisos]
            teclas[Teclas] --> motor[Motor]
            dic[(Diccionarios,<br/>solo lectura)] --> motor
            motor <--> aprendido[(Lo aprendido,<br/>solo con permiso)]
        end
        motor --> app[La app donde se escribe]
    end
    app -.->|lo que haga esa app| red((Internet))
    sigilo x--x|sin permiso| red
```

| | |
| --- | --- |
| **Internet** | La app no pide el permiso, así que Android bloquea cualquier conexión que intentara abrir. Tampoco pide ningún otro. |
| **Qué guarda** | Los ajustes, los idiomas y GIF agregados, y cuántas palabras se escribieron y se corrigieron: dos totales para mostrarlos, no cuáles fueron. Si se activa el aprendizaje, también cuántas veces se usó cada palabra, cuál iba antes, y los emojis y GIF recientes. Nunca textos enteros, fechas ni en qué app se escribió. |
| **Qué deja afuera** | Números y signos. Una palabra que no está en los diccionarios queda solo en memoria hasta la tercera vez que se escribe, y se pierde si el teclado se reinicia antes. La que iba antes de cada una se guarda solo si el par se repite. Una contraseña escrita en un campo de contraseña nunca se aprende; una escrita varias veces en un campo común podría aprenderse. |
| **Dónde** | En el espacio privado de la app, que las demás no pueden leer. No entra en las copias en la nube ni se pasa a otro teléfono, así que conviene guardar los GIF también en otro lado. Una app recibe solo el GIF que se le envía, sin su nombre. |
| **Qué lee** | Las letras alrededor del cursor, hasta 200, para conocer la frase. No las guarda. |

Para comprobarlo sin creerle a esta página:

- En el teléfono: *Ajustes → Aplicaciones → Sigilo → Permisos* no muestra ninguno. En los tres puntos está la lista completa, con internet.
- En una computadora: `aapt2 dump permissions sigilo-*.apk` escribe solo el nombre del paquete.
- O leer [el manifiesto](android/src/main/AndroidManifest.xml) y [compilarlo](#compilarlo). `./dev apk` falla si la app pide algo.

**Contra qué no protege.** La app donde se escribe recibe el texto, como con cualquier teclado. Quien tenga el teléfono desbloqueado
puede abrir los ajustes y ver lo aprendido. No tiene más cifrado que el que Android le da a todo el teléfono. Nadie de afuera
revisó el código todavía.

## Cómo funciona

```mermaid
flowchart TD
    toque[Toque: puntos y tiempos] --> vista[KeyboardView<br/>¿tocar, deslizar o mantener?]
    vista -->|tocar| tocar[TapDecoder<br/>palabras que explican dónde cayeron los dedos]
    vista -->|deslizar| deslizar[SwipeDecoder<br/>palabras cuyo camino se parece al trazo]
    lexico[(Lexicon<br/>60.000 palabras por idioma)] --> tocar & deslizar
    contexto[Context<br/>qué tan probable es cada palabra aquí,<br/>por idioma y por costumbre] --> tocar & deslizar
    tocar & deslizar --> typist[Typist<br/>mayúsculas, espacios, correcciones, deshacer]
    typist --> campo[El campo de la app]
    typist -->|si el aprendizaje está activo| personal[(Personal<br/>las costumbres, para Context)]
```

- **Tocar.** Busca en un árbol con todas las palabras las que mejor explican dónde cayó cada dedo, contando letras de más, de menos
  y cambiadas de lugar.
- **Deslizar.** Cada palabra tiene un camino ideal sobre las teclas. Se compara el trazo con el de las palabras que empiezan y
  terminan cerca, la idea de [SHARK²](https://en.wikipedia.org/wiki/ShapeWriter). Cuánto pesa cada diferencia se ajustó con trazos reales.
- **Contexto.** Las dos cosas se combinan con lo probable que es cada palabra después de la anterior, en cada idioma, y con lo que
  suele escribir la persona.

No hay red neuronal ni modelo que descargar: son cuentas y geometría, unas 1.000 líneas de Kotlin sin bibliotecas.

| Carpeta | Qué tiene |
| --- | --- |
| [engine](engine/src/commonMain/kotlin) | Los decodificadores y la lógica de escritura, en Kotlin Multiplatform. No abre archivos ni conexiones. |
| [android](android/src/main) | El teclado: teclas, emojis, GIF, ajustes y guardado |
| [device-test](device-test/src/main/kotlin/Fingers.kt) | Usa el teclado desde afuera, como lo haría una persona |
| [web](web) | Una demo del mismo motor en el navegador |
| [dictionaries](dictionaries), [languages](languages) | Palabras y pares de palabras, armados por [tools](tools) desde fuentes públicas: los que trae la app y los que se agregan |

## Qué tan bien anda

`./dev eval swipes swipes-es taps-es taps-en`, el 27 de diciembre de 2026:

| Qué | Con qué | Resultado |
| --- | --- | --- |
| Deslizar en inglés | 4.157 trazos de personas reales, no usados para ajustar los pesos | 85,8% a la primera, 92,1% entre las tres primeras |
| Deslizar en español | 3.090 trazos **simulados** | 89,3% a la primera, 96,9% entre las tres primeras |
| Tocar en español | 4.475 palabras con errores **simulados** | corrige el 89,8% de las mal escritas y daña el 0,6% de las bien escritas |
| Tocar en inglés | 4.738 palabras con errores **simulados** | corrige el 91,9% y daña el 0,1% |

Lo simulado sirve para comparar una versión con otra, no para saber cómo se siente en la mano. Las palabras anteriores se dan por bien
escritas. Tener los dos idiomas a la vez cuesta menos de un punto frente a tener solo el correcto. No está comparado con Gboard ni con
otros teclados. El alemán y el portugués están [medidos aparte](docs/languages.es.md).

## Compilarlo

Hace falta un JDK 21 y, para la app, el SDK de Android con `ANDROID_HOME` definido.

```sh
./dev test      # las pruebas del motor
./dev apk       # el teclado; firmado con una clave de pruebas si no hay una propia
./dev install   # lo pone en un teléfono conectado por USB
./dev device    # usa el teclado en un emulador, con dedos simulados, y comprueba lo que queda escrito
./dev build && ./dev web   # la demo, en http://localhost:5180
```

`./dev data` vuelve a armar los diccionarios. Baja unos 220 MB de fuentes públicas y necesita Python 3 y Hunspell con `en_US`.

### Otro idioma

No hace falta otra versión de la app: [docs/languages.es.md](docs/languages.es.md) explica cómo armar el archivo de uno y medirlo.

## Lo que falta

- Leer las teclas en voz alta con TalkBack.
- Corregir el desvío propio de cada dedo.
- Teclas para alfabetos distintos del latino.

No va a buscar GIF en línea: necesitaría internet.

Es una primera versión. Se probó en un emulador con Android 16: escritura, contraseñas, números, direcciones, el buscador
de una página web, agregar un idioma y GIF, la pantalla de bloqueo después de reiniciar y el teléfono acostado. Está hecha para Android 8 en adelante, pero no se probó en versiones anteriores.

## Licencia

[GPL 3.0 o posterior](LICENSE), diccionarios incluidos. De dónde sale cada cosa está en [NOTICE.md](NOTICE.md).
