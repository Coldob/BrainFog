package com.app;

import com.app.ui.MainPanel;
import com.formdev.flatlaf.FlatDarkLaf;
import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;

public class Main {
    public static void main(String[] args) {
        System.setProperty("apple.awt.application.name", "BrainFog");
        System.setProperty("apple.awt.application.appearance", "NSAppearanceNameDarkAqua");

        FlatDarkLaf.setup();

        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("BrainFog");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setMinimumSize(new Dimension(760, 620));
            frame.setSize(860, 680);

            applyAppIcon(frame);

            frame.setContentPane(new MainPanel());
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }

    private static void applyAppIcon(JFrame frame) {
        try (InputStream is = Main.class.getResourceAsStream("/icon.png")) {
            if (is != null) {
                BufferedImage icon = ImageIO.read(is);
                frame.setIconImage(icon);
                if (Taskbar.isTaskbarSupported()) {
                    Taskbar taskbar = Taskbar.getTaskbar();
                    if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                        taskbar.setIconImage(icon);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }
}
