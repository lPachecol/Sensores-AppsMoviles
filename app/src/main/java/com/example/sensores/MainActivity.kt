package com.example.sensores

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs

class MainActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var acelerometro: Sensor? = null
    private var giroscopio: Sensor? = null
    private var proximidad: Sensor? = null

    private lateinit var tablero: View
    private lateinit var aro: View
    private lateinit var poste: View
    private lateinit var marcador: TextView
    private lateinit var estado: TextView
    private lateinit var movimiento: TextView

    private var puntos = 0
    private var posicionPoste = 0
    private var lanzando = false
    private var encestado = false
    private var cerca = false
    private var ultimoGiro = 0L
    private var ultimaSacudida = 0L
    private var ultimaLectura = 0L
    private var ejeSacudida = ""
    private val gravedad = FloatArray(3)
    private var primeraLectura = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        tablero = findViewById(R.id.tablero)
        aro = findViewById(R.id.aro)
        poste = findViewById(R.id.poste)
        marcador = findViewById(R.id.puntos)
        estado = findViewById(R.id.estado)
        movimiento = findViewById(R.id.movimiento)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        acelerometro = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        giroscopio = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        proximidad = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

        puntos = savedInstanceState?.getInt("puntos") ?: 0
        marcador.text = "Puntos: $puntos"
        tablero.post { colocarAroAlInicio() }
    }

    override fun onResume() {
        super.onResume()
        ultimaLectura = 0L
        ultimoGiro = 0L
        primeraLectura = true
        cerca = false
        val faltantes = mutableListOf<String>()
        for ((sensor, nombre) in listOf(
            acelerometro to "acelerómetro",
            giroscopio to "giroscopio",
            proximidad to "proximidad"
        )) {
            if (sensor == null || !sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)) {
                faltantes.add(nombre)
            }
        }
        if (faltantes.isNotEmpty()) {
            estado.text = "Sensores no disponibles: ${faltantes.joinToString()}"
        }
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        if (lanzando) colocarAroAlInicio()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("puntos", puntos)
        super.onSaveInstanceState(outState)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> detectarSacudida(event)
            Sensor.TYPE_GYROSCOPE -> moverAro(event)
            Sensor.TYPE_PROXIMITY -> {
                val ahoraCerca = event.values[0] < event.sensor.maximumRange
                if (ahoraCerca && !cerca) {
                    colocarAroAlInicio()
                    posicionPoste = (posicionPoste + 1) % 3
                    val desplazamiento = ((tablero.width - aro.width) / 3f).coerceAtLeast(0f)
                    poste.translationX = when (posicionPoste) {
                        1 -> -desplazamiento
                        2 -> desplazamiento
                        else -> 0f
                    }
                    estado.text = "Aro al centro. Apunta al poste."
                }
                cerca = ahoraCerca
            }
        }
    }

    private fun detectarSacudida(event: SensorEvent) {
        val valores = event.values
        if (primeraLectura) {
            valores.copyInto(gravedad, endIndex = 3)
            primeraLectura = false
        }

        // El promedio suavizado aproxima la gravedad para distinguir una sacudida.
        var ejeMayor = 0
        var cambioMayor = 0f
        for (eje in gravedad.indices) {
            gravedad[eje] = 0.9f * gravedad[eje] + 0.1f * valores[eje]
            val cambio = abs(valores[eje] - gravedad[eje])
            if (cambio > cambioMayor) {
                ejeMayor = eje
                cambioMayor = cambio
            }
        }

        val tiempo = event.timestamp
        if (cambioMayor > 7f && tiempo - ultimaSacudida > 650_000_000L) {
            ejeSacudida = " · Sacudida en ${"XYZ"[ejeMayor]}"
            ultimaSacudida = tiempo
            if (!lanzando && !encestado && !cerca && tablero.width > 0) lanzarAro()
        }
        if (tiempo - ultimaLectura > 150_000_000L) {
            movimiento.text = "Acelerómetro · X %.1f   Y %.1f   Z %.1f%s".format(
                lecturaVisible(valores[0] - gravedad[0]),
                lecturaVisible(valores[1] - gravedad[1]),
                lecturaVisible(valores[2] - gravedad[2]),
                ejeSacudida
            )
            ultimaLectura = tiempo
        }
    }

    private fun moverAro(event: SensorEvent) {
        val anterior = ultimoGiro
        ultimoGiro = event.timestamp
        if (anterior == 0L || lanzando || encestado || tablero.width <= aro.width) return

        val velocidad = event.values[2]
        if (abs(velocidad) < 0.08f) return
        val segundos = (event.timestamp - anterior) / 1_000_000_000f
        val limite = (tablero.width - aro.width) / 2f
        aro.translationX = (aro.translationX - velocidad * segundos * dp(165))
            .coerceIn(-limite, limite)
    }

    private fun lanzarAro() {
        lanzando = true
        val alineado = abs(aro.translationX - poste.translationX) <= dp(18)
        estado.text = "Aro en el agua…"
        aro.animate().translationY(-dp(145)).setDuration(300).withEndAction {
            aro.animate().translationY(if (alineado) -dp(20) else 0f)
                .setDuration(350).withEndAction {
                    lanzando = false
                    encestado = alineado
                    if (alineado) {
                        puntos++
                        marcador.text = "Puntos: $puntos"
                        estado.text = "¡Encestaste! Acerca el dedo para recuperar el aro."
                    } else {
                        estado.text = "Alinea el aro con el poste y vuelve a lanzar."
                    }
                }.start()
        }.start()
    }

    private fun colocarAroAlInicio() {
        aro.animate().withEndAction(null).cancel()
        aro.translationX = 0f
        aro.translationY = 0f
        lanzando = false
        encestado = false
    }

    private fun lecturaVisible(valor: Float): Float = if (abs(valor) < 0.1f) 0f else valor

    private fun dp(valor: Int): Float = valor * resources.displayMetrics.density

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
