package com.librompaz.app.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librompaz.app.data.remote.ConfigServidor
import com.librompaz.app.ui.screen.LoginScreen
import com.librompaz.app.ui.theme.LibroMpazTheme
import com.librompaz.app.viewmodel.LibroMpazViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pruebas de interfaz con Compose UI Test. Se ejecutan en un emulador o dispositivo:
 *   ./gradlew connectedDebugAndroidTest   (o "Run" sobre esta clase en Android Studio)
 *
 *  U01 con el correo y la clave vacíos, al tocar "Ingresar" aparecen los mensajes junto a cada campo
 *  U02 la clave está oculta por defecto y el botón la muestra y la vuelve a ocultar (RNF-08)
 *  U03 en modo servidor, el cuadro "Servidor" rechaza una dirección pública sin guardarla (RN-01, RNF-07)
 */
@RunWith(AndroidJUnit4::class)
class LoginScreenTest {

    @get:Rule
    val reglaCompose = createComposeRule()

    private lateinit var viewModel: LibroMpazViewModel

    @Before
    fun preparar() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            viewModel = LibroMpazViewModel(app)
            viewModel.cambiarModoLocal(true)
        }
        reglaCompose.setContent { LibroMpazTheme { LoginScreen(viewModel = viewModel, onIngresar = {}) } }
        // Espera a que la base local esté lista (el botón "Ingresar" muestra un indicador mientras tanto).
        reglaCompose.waitUntil(timeoutMillis = 10_000) { viewModel.datosListos.value }
    }

    @After
    fun limpiar() {
        // La preferencia de modo queda guardada en el equipo: se deja la app en modo local, como se entrega.
        InstrumentationRegistry.getInstrumentation().runOnMainSync { viewModel.cambiarModoLocal(true) }
    }

    @Test
    fun camposVaciosMuestranErrorJuntoAlCampo() {
        reglaCompose.onNodeWithText("Ingresar").performClick()
        reglaCompose.onNodeWithText("El correo es obligatorio").assertIsDisplayed()
        reglaCompose.onNodeWithText("La clave es obligatoria").assertIsDisplayed()
    }

    @Test
    fun laClaveEstaOcultaPorDefecto() {
        reglaCompose.onNodeWithText("Clave").performTextInput("docente123")
        // Oculta: el texto escrito no aparece en pantalla.
        assertEquals(0, reglaCompose.onAllNodesWithText("docente123").fetchSemanticsNodes().size)

        reglaCompose.onNodeWithContentDescription("Mostrar clave").performClick()
        reglaCompose.onNodeWithText("docente123").assertIsDisplayed()

        reglaCompose.onNodeWithContentDescription("Ocultar clave").performClick()
        assertEquals(0, reglaCompose.onAllNodesWithText("docente123").fetchSemanticsNodes().size)
    }

    @Test
    fun elCuadroServidorRechazaUnaDireccionPublica() {
        reglaCompose.onNodeWithText("Servidor").performClick()
        // Pasa a modo servidor desde el propio cuadro (interruptor "Modo local (sin servidor)").
        InstrumentationRegistry.getInstrumentation().runOnMainSync { viewModel.cambiarModoLocal(false) }
        val vigente = viewModel.servidorVigente.value

        reglaCompose.onNodeWithText("Dirección del servidor").performTextReplacement("https://api.ejemplo.com")
        reglaCompose.onNodeWithText("Guardar").performClick()

        reglaCompose.onNodeWithText(ConfigServidor.MENSAJE_NO_LOCAL).assertIsDisplayed()
        assertEquals("la dirección pública no se guarda", vigente, viewModel.servidorVigente.value)
    }
}
