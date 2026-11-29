package org.ncaanext.isobuilder

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import javax.swing.UIManager

/** Optional offscreen rendering of the real Swing layout; not an interactive UI test. */
class GuiPreviewTest {
    @Test fun renderDesktopLayout() {
        val destination = System.getenv("PS2_GUI_PREVIEW")
        val fixture = System.getenv("PS2_GUI_PREVIEW_ISO")
        assumeTrue(destination != null && fixture != null && !GraphicsEnvironment.isHeadless())
        val project = IsoProject.open(File(fixture!!))
        SwingUtilities.invokeAndWait {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
            val frame = BuilderWindow()
            try {
                frame.displayProject(project); frame.addNotify(); frame.validate()
                val content = frame.contentPane
                content.setSize(1080, 720)
                fun layout(container: java.awt.Container) { container.doLayout(); container.components.filterIsInstance<java.awt.Container>().forEach(::layout) }
                layout(content)
                val image = BufferedImage(content.width, content.height, BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics(); try { content.printAll(g) } finally { g.dispose() }
                check(ImageIO.write(image, "png", File(destination!!)))
            } finally { frame.dispose() }
        }
    }
}
