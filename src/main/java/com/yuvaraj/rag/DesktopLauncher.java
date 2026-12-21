package com.yuvaraj.rag;

import java.awt.Color;
import java.awt.Desktop;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * When run as the installed desktop app (rag.desktop.enabled=true): opens the UI in the browser and
 * adds a tray / menu bar icon to reopen it or quit, since there is no terminal to stop it from.
 */
@Component
@ConditionalOnProperty(name = "rag.desktop.enabled", havingValue = "true")
public class DesktopLauncher {

    private static final Logger log = LoggerFactory.getLogger(DesktopLauncher.class);

    @EventListener
    public void onReady(ApplicationReadyEvent event) {
        ConfigurableApplicationContext context = event.getApplicationContext();
        String url = "http://127.0.0.1:" + context.getEnvironment().getProperty("local.server.port");
        log.info("Local RAG is ready at {}", url);
        addTrayIcon(url, context);
        openBrowser(url);
    }

    static void openBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception e) {
            log.warn("Couldn't open the browser; open {} yourself", url, e);
        }
    }

    private static void addTrayIcon(String url, ConfigurableApplicationContext context) {
        if (!SystemTray.isSupported()) {
            return;
        }
        PopupMenu menu = new PopupMenu();
        MenuItem open = new MenuItem("Open Local RAG");
        open.addActionListener(e -> openBrowser(url));
        MenuItem quit = new MenuItem("Quit");
        quit.addActionListener(e -> System.exit(SpringApplication.exit(context)));
        menu.add(open);
        menu.addSeparator();
        menu.add(quit);

        TrayIcon icon = new TrayIcon(icon(), "Local RAG", menu);
        icon.setImageAutoSize(true);
        icon.addActionListener(e -> openBrowser(url));
        try {
            SystemTray.getSystemTray().add(icon);
        } catch (Exception e) {
            log.warn("Couldn't add the tray icon", e);
        }
    }

    /** A simple "R" badge, drawn so no image file is needed. */
    private static BufferedImage icon() {
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x4f46e5));
        g.fillRoundRect(0, 0, 32, 32, 10, 10);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.drawString("R", 9, 24);
        g.dispose();
        return image;
    }
}
