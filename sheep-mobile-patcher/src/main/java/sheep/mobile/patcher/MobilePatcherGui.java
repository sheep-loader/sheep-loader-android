package sheep.mobile.patcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Standalone Swing GUI for the mobile patcher tool (no game files bundled). */
public final class MobilePatcherGui {
    private MobilePatcherGui() {
    }

    public static void launch() {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("GUI is unavailable in a headless environment; use the CLI commands (info/patch/pack-mod).");
            return;
        }
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                new Frame().setVisible(true);
            }
        });
    }

    private static final class Frame extends JFrame {
        private final JTextField inputField = new JTextField(38);
        private final JTextField outputField = new JTextField(38);
        private final JTextField modDirField = new JTextField(ApkPatcher.DEFAULT_MOD_DIR, 38);
        private final JTextField ksField = new JTextField(38);
        private final JPasswordField ksPassField = new JPasswordField(14);
        private final JTextField ksAliasField = new JTextField("sheep-mobile", 14);
        private final JCheckBox ownLegitCopy = new JCheckBox("I own a legitimate copy of Age of History 3 (required to disable PairIP)");
        private final JTextArea logArea = new JTextArea(18, 86);
        private final JLabel status = new JLabel("Ready");
        private final JButton checkButton = new JButton("1. Check compatibility");
        private final JButton patchButton = new JButton("2. Patch APK & sign");
        private final JButton packButton = new JButton("Convert mod JAR -> DEX");

        Frame() {
            super("Sheep Mobile Patcher");
            setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            setMinimumSize(new Dimension(920, 650));
            JPanel root = new JPanel(new BorderLayout(8, 8));
            root.setBorder(new EmptyBorder(10, 10, 10, 10));

            JPanel form = new JPanel(new GridBagLayout());
            GridBagConstraints gc = new GridBagConstraints();
            gc.insets = new Insets(3, 3, 3, 3);
            gc.anchor = GridBagConstraints.WEST;
            gc.fill = GridBagConstraints.HORIZONTAL;
            int row = 0;
            addRow(form, gc, row++, "Original APK (yours):", inputField, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { chooseInput(); }
            }, "Browse...");
            addRow(form, gc, row++, "Patched output APK:", outputField, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { chooseOutput(); }
            }, "Browse...");
            addRow(form, gc, row++, "Phone mod directory:", modDirField, null, null);
            addRow(form, gc, row++, "Keystore (empty = default ~/.sheep/mobile):", ksField, new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { chooseKeystore(); }
            }, "Browse...");
            addRow(form, gc, row++, "Keystore password / alias:", ksPassField, null, null);
            JPanel aliasPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            aliasPanel.add(new JLabel("alias:"));
            aliasPanel.add(ksAliasField);
            // Place alias in the same row as password via a small wrapper below.
            gc.gridx = 1; gc.gridy = row;
            JPanel pw = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            pw.add(ksPassField);
            pw.add(new JLabel("alias:"));
            pw.add(ksAliasField);
            form.add(pw, gc);
            row++;
            gc.gridx = 0; gc.gridy = row; gc.gridwidth = 3;
            JLabel hint = new JLabel("The input APK is never modified. Default signing key: " + KeystoreManager.defaultKeystore().getAbsolutePath());
            hint.setForeground(Color.DARK_GRAY);
            form.add(hint, gc);
            row++;
            gc.gridx = 0; gc.gridy = row; gc.gridwidth = 3;
            form.add(ownLegitCopy, gc);
            row++;
            root.add(form, BorderLayout.NORTH);

            logArea.setEditable(false);
            logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            root.add(new JScrollPane(logArea), BorderLayout.CENTER);

            JPanel bottom = new JPanel(new BorderLayout(6, 6));
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
            checkButton.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { doCheck(); }
            });
            patchButton.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { doPatch(); }
            });
            packButton.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { doPackMod(); }
            });
            JButton openKey = new JButton("Open key folder");
            openKey.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { openFolder(KeystoreManager.defaultDir()); }
            });
            buttons.add(checkButton);
            buttons.add(patchButton);
            buttons.add(packButton);
            buttons.add(openKey);
            bottom.add(buttons, BorderLayout.NORTH);
            bottom.add(status, BorderLayout.SOUTH);
            root.add(bottom, BorderLayout.SOUTH);
            setContentPane(root);
            pack();
            setLocationRelativeTo(null);
        }

        private void addRow(JPanel form, GridBagConstraints gc, int row, String label, JTextField field,
                            ActionListener browse, String buttonText) {
            gc.gridy = row;
            gc.gridx = 0;
            gc.gridwidth = 1;
            gc.weightx = 0;
            form.add(new JLabel(label), gc);
            gc.gridx = 1;
            gc.weightx = 1;
            form.add(field, gc);
            gc.gridx = 2;
            gc.weightx = 0;
            if (buttonText != null) {
                JButton b = new JButton(buttonText);
                if (browse != null) b.addActionListener(browse);
                form.add(b, gc);
            }
        }

        private void chooseInput() {
            JFileChooser c = new JFileChooser();
            c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            if (c.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                File f = c.getSelectedFile();
                inputField.setText(f.getAbsolutePath());
                if (outputField.getText().trim().isEmpty()) {
                    String name = f.getName();
                    String base = name.toLowerCase().endsWith(".apk") ? name.substring(0, name.length() - 4) : name;
                    outputField.setText(new File(f.getParentFile(), base + "-sheep.apk").getAbsolutePath());
                }
            }
        }

        private void chooseOutput() {
            JFileChooser c = new JFileChooser();
            c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("APK files (*.apk)", "apk"));
            if (c.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                File f = c.getSelectedFile();
                if (!f.getName().toLowerCase().endsWith(".apk")) f = new File(f.getParentFile(), f.getName() + ".apk");
                outputField.setText(f.getAbsolutePath());
            }
        }

        private void chooseKeystore() {
            JFileChooser c = new JFileChooser();
            if (c.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                ksField.setText(c.getSelectedFile().getAbsolutePath());
            }
        }

        private File requireInput() {
            String s = inputField.getText() == null ? "" : inputField.getText().trim();
            if (s.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Choose the original game APK first.", "Missing APK", JOptionPane.WARNING_MESSAGE);
                return null;
            }
            File f = new File(s);
            if (!f.isFile()) {
                JOptionPane.showMessageDialog(this, "APK not found: " + s, "Missing APK", JOptionPane.WARNING_MESSAGE);
                return null;
            }
            return f;
        }

        private void appendLog(String text) {
            logArea.append(text);
            if (!text.endsWith("\n")) logArea.append("\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }

        private void setBusy(boolean busy) {
            checkButton.setEnabled(!busy);
            patchButton.setEnabled(!busy);
            packButton.setEnabled(!busy);
        }

        private void runTask(final String label, final java.util.concurrent.Callable<String> task, final boolean longTask) {
            setBusy(true);
            status.setText(label);
            appendLog("== " + label + " ==");
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    final StringBuilder out = new StringBuilder();
                    try {
                        out.append(task.call());
                    } catch (Throwable ex) {
                        out.append("ERROR: ").append(ex.getMessage() == null ? ex.toString() : ex.getMessage()).append('\n');
                    }
                    SwingUtilities.invokeLater(new Runnable() {
                        @Override
                        public void run() {
                            appendLog(out.toString());
                            setBusy(false);
                            status.setText("Done");
                        }
                    });
                }
            }, "sheep-mobile-gui-worker");
            t.setDaemon(true);
            t.start();
        }

        private void doCheck() {
            final File input = requireInput();
            if (input == null) return;
            runTask("Checking compatibility", new java.util.concurrent.Callable<String>() {
                @Override public String call() throws Exception {
                    PatchReport r = ApkPatcher.inspect(input);
                    StringBuilder sb = new StringBuilder(r.toText());
                    if (r.alreadyPatched) sb.append("\nThis APK is already patched; patch a fresh original APK.\n");
                    else if ("active".equals(r.pairip) && !r.pairipRecognized) sb.append("\nUnrecognized PairIP layout; this variant cannot be neutralized safely.\n");
                    else if ("active".equals(r.pairip)) sb.append("\nPairIP protection detected; \"2. Patch APK & sign\" will neutralize it. "
                            + "You must own a legitimate copy of the game and tick the checkbox.\n");
                    else if (!r.missingRequired.isEmpty()) sb.append("\nRequired hook targets are missing; wrong game version or incomplete APK.\n");
                    return sb.toString();
                }
            }, false);
        }

        private void doPatch() {
            final File input = requireInput();
            if (input == null) return;
            final String out = outputField.getText() == null ? "" : outputField.getText().trim();
            if (out.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Choose an output APK path.", "Missing output", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!ownLegitCopy.isSelected()) {
                JOptionPane.showMessageDialog(this,
                        PairipPatcher.DISCLAIMER + "\n\nTick the checkbox to confirm that you own a legitimate copy before patching.",
                        "Legitimate copy required", JOptionPane.WARNING_MESSAGE);
                return;
            }
            final PatchOptions opts = new PatchOptions();
            opts.output = new File(out);
            opts.ownLegitCopy = true;
            String md = modDirField.getText() == null ? "" : modDirField.getText().trim();
            if (!md.isEmpty()) opts.modDir = md;
            String ks = ksField.getText() == null ? "" : ksField.getText().trim();
            if (!ks.isEmpty()) {
                opts.keystore = new File(ks);
                opts.storePass = new String(ksPassField.getPassword());
                String alias = ksAliasField.getText() == null ? "" : ksAliasField.getText().trim();
                if (!alias.isEmpty()) opts.keyAlias = alias;
            }
            int confirm = JOptionPane.showConfirmDialog(this,
                    "Patch this APK into:\n" + opts.output.getAbsolutePath()
                            + "\n\nPairIP protection in the input APK will be neutralized (legitimate copies only)."
                            + "\nThe original APK is not modified. Patching can take a couple of minutes.",
                    "Patch APK", JOptionPane.OK_CANCEL_OPTION);
            if (confirm != JOptionPane.OK_OPTION) return;
            runTask("Patching APK", new java.util.concurrent.Callable<String>() {
                @Override public String call() throws Exception {
                    PatchReport r = ApkPatcher.patch(input, opts);
                    StringBuilder sb = new StringBuilder(r.toText());
                    sb.append("\nNext steps:\n")
                            .append("  1. Copy ").append(r.outputPath).append(" to the phone and install it (uninstall old version first if signing key changed).\n")
                            .append("  2. Launch once and grant \"All files access\" permission, then reopen the game.\n")
                            .append("  3. Put data mods / DEX mod jars into ").append(opts.modDir).append("\n")
                            .append("  4. Check logs at ").append(opts.modDir).append("/.sheep/logs/latest.log\n");
                    return sb.toString();
                }
            }, true);
        }

        private void doPackMod() {
            JFileChooser c = new JFileChooser();
            c.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Mod JAR (*.jar)", "jar"));
            if (c.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            final File in = c.getSelectedFile();
            File defOut = new File(in.getParentFile(), in.getName().replaceAll("\\.jar$", "") + "-android.jar");
            JFileChooser save = new JFileChooser();
            save.setSelectedFile(defOut);
            if (save.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            final File out = save.getSelectedFile();
            runTask("Converting mod JAR to DEX jar", new java.util.concurrent.Callable<String>() {
                @Override public String call() throws Exception {
                    return PackModTool.convert(in, out);
                }
            }, true);
        }

        private void openFolder(File dir) {
            try {
                if (!dir.isDirectory()) dir.mkdirs();
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(dir);
                } else {
                    appendLog("Key folder: " + dir.getAbsolutePath());
                }
            } catch (Throwable t) {
                appendLog("Unable to open folder: " + t);
            }
        }
    }
}
