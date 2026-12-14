package ui.client;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/** Palette, police et composants dessinés de l'espace étudiant (aucune image externe). */
final class Composants {

    static final Color FOND = new Color(0xF2F5FB);
    static final Color MARINE = new Color(0x13203F);
    static final Color MARINE_SURVOL = new Color(0x1D2E57);
    static final Color BLEU = new Color(0x2F6FDE);
    static final Color TEXTE = new Color(0x1B2540);
    static final Color DISCRET = new Color(0x6B7686);
    static final Color BORDURE = new Color(0xDDE3EC);
    static final Color VERT = new Color(0x1F9D55);
    static final Color ORANGE = new Color(0xEF6C00);
    static final Color ROUGE = new Color(0xC62828);
    static final Color VIOLET = new Color(0x6D3FC4);
    static final Color GRIS = new Color(0x607D8B);

    private static final Font BASE = choisirPolice();

    private Composants() { }

    static Font police(int style, float taille) {
        return BASE.deriveFont(style, taille);
    }

    private static Font choisirPolice() {
        Set<String> dispo = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String nom : new String[] {"Segoe UI", "Helvetica Neue", "Arial"}) {
            if (dispo.contains(nom)) {
                return new Font(nom, Font.PLAIN, 12);
            }
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    }

    static Graphics2D lisse(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    static JLabel etiquette(String texte, int style, float taille, Color couleur) {
        JLabel l = new JLabel(texte);
        l.setFont(police(style, taille));
        l.setForeground(couleur);
        return l;
    }

    // ------------------------------------------------------------------ icônes vectorielles

    enum Icone { ACCUEIL, EXAMENS, RESULTATS, PROFIL, SORTIE, CALENDRIER, VALIDE, GRAPHIQUE, HORLOGE, CHAPEAU }

    /** Dessine une icône dans le carré (x, y, t, t). */
    static void dessiner(Graphics2D g, Icone icone, float x, float y, float t, Color c) {
        dessiner(g, icone, x, y, t, c, Color.WHITE);
    }

    /** @param contraste couleur des détails intérieurs (trait de la coche, lignes du document...) */
    static void dessiner(Graphics2D g, Icone icone, float x, float y, float t, Color c, Color contraste) {
        g.setColor(c);
        g.setStroke(new BasicStroke(t / 12f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        float u = t / 24f;
        switch (icone) {
            case ACCUEIL: {
                Polygon toit = new Polygon(
                        new int[] {(int) (x + 12 * u), (int) (x + 2 * u), (int) (x + 22 * u)},
                        new int[] {(int) (y + 3 * u), (int) (y + 12 * u), (int) (y + 12 * u)}, 3);
                g.fill(toit);
                g.fill(new RoundRectangle2D.Float(x + 5 * u, y + 11 * u, 14 * u, 10 * u, 2 * u, 2 * u));
                break;
            }
            case EXAMENS: {
                g.fill(new RoundRectangle2D.Float(x + 4 * u, y + 2 * u, 16 * u, 20 * u, 3 * u, 3 * u));
                g.setColor(contraste);
                for (int i = 0; i < 3; i++) {
                    g.fill(new RoundRectangle2D.Float(x + 7.5f * u, y + (7 + i * 4) * u, 9 * u, 1.8f * u, u, u));
                }
                break;
            }
            case RESULTATS:
            case GRAPHIQUE: {
                g.fill(new RoundRectangle2D.Float(x + 3 * u, y + 12 * u, 5 * u, 9 * u, 1.5f * u, 1.5f * u));
                g.fill(new RoundRectangle2D.Float(x + 9.5f * u, y + 4 * u, 5 * u, 17 * u, 1.5f * u, 1.5f * u));
                g.fill(new RoundRectangle2D.Float(x + 16 * u, y + 8 * u, 5 * u, 13 * u, 1.5f * u, 1.5f * u));
                break;
            }
            case PROFIL: {
                g.fill(new Ellipse2D.Float(x + 7.5f * u, y + 2.5f * u, 9 * u, 9 * u));
                g.fill(new Arc2D.Float(x + 3.5f * u, y + 13 * u, 17 * u, 17 * u, 0, 180, Arc2D.PIE));
                break;
            }
            case SORTIE: {
                g.draw(new RoundRectangle2D.Float(x + 3 * u, y + 3 * u, 10 * u, 18 * u, 2 * u, 2 * u));
                g.drawLine((int) (x + 10 * u), (int) (y + 12 * u), (int) (x + 21 * u), (int) (y + 12 * u));
                g.drawLine((int) (x + 17 * u), (int) (y + 8 * u), (int) (x + 21 * u), (int) (y + 12 * u));
                g.drawLine((int) (x + 17 * u), (int) (y + 16 * u), (int) (x + 21 * u), (int) (y + 12 * u));
                break;
            }
            case CALENDRIER: {
                g.fill(new RoundRectangle2D.Float(x + 3 * u, y + 4 * u, 18 * u, 17 * u, 3 * u, 3 * u));
                g.setColor(contraste);
                g.fill(new RoundRectangle2D.Float(x + 5.5f * u, y + 10 * u, 13 * u, 8 * u, 1.5f * u, 1.5f * u));
                g.setColor(c);
                g.fill(new RoundRectangle2D.Float(x + 7 * u, y + 1.5f * u, 2.5f * u, 5 * u, u, u));
                g.fill(new RoundRectangle2D.Float(x + 14.5f * u, y + 1.5f * u, 2.5f * u, 5 * u, u, u));
                break;
            }
            case VALIDE: {
                g.fill(new Ellipse2D.Float(x + 2 * u, y + 2 * u, 20 * u, 20 * u));
                g.setColor(contraste);
                g.setStroke(new BasicStroke(t / 9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) (x + 7 * u), (int) (y + 12.5f * u), (int) (x + 10.5f * u), (int) (y + 16 * u));
                g.drawLine((int) (x + 10.5f * u), (int) (y + 16 * u), (int) (x + 17 * u), (int) (y + 8.5f * u));
                break;
            }
            case HORLOGE: {
                g.setStroke(new BasicStroke(t / 9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Ellipse2D.Float(x + 3 * u, y + 3 * u, 18 * u, 18 * u));
                g.drawLine((int) (x + 12 * u), (int) (y + 7 * u), (int) (x + 12 * u), (int) (y + 12 * u));
                g.drawLine((int) (x + 12 * u), (int) (y + 12 * u), (int) (x + 16 * u), (int) (y + 14.5f * u));
                break;
            }
            case CHAPEAU:
            default: {
                Polygon losange = new Polygon(
                        new int[] {(int) (x + 12 * u), (int) (x + 1 * u), (int) (x + 12 * u), (int) (x + 23 * u)},
                        new int[] {(int) (y + 4 * u), (int) (y + 9.5f * u), (int) (y + 15 * u), (int) (y + 9.5f * u)}, 4);
                g.fill(losange);
                g.fill(new Arc2D.Float(x + 5 * u, y + 11 * u, 14 * u, 10 * u, 180, 180, Arc2D.CHORD));
                break;
            }
        }
    }

    /** Petit carré coloré portant une icône blanche (cartes de statistiques). */
    static final class Pastille extends JComponent {
        private static final long serialVersionUID = 1L;
        private final Icone icone;
        private final Color couleur;

        Pastille(Icone icone, Color couleur, int taille) {
            this.icone = icone;
            this.couleur = couleur;
            setPreferredSize(new Dimension(taille, taille));
            setMinimumSize(new Dimension(taille, taille));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(couleur);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
            float t = getWidth() * 0.56f;
            dessiner(g2, icone, (getWidth() - t) / 2f, (getHeight() - t) / 2f, t, Color.WHITE, couleur);
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ conteneurs

    /** Panneau blanc à coins arrondis ; teinte et bordure optionnelles (cartes de statistiques). */
    static class Carte extends JPanel {
        private static final long serialVersionUID = 1L;
        private final Color fond;
        private final Color bord;

        Carte(java.awt.LayoutManager disposition) {
            this(disposition, Color.WHITE, BORDURE);
        }

        Carte(java.awt.LayoutManager disposition, Color fond, Color bord) {
            super(disposition);
            this.fond = fond;
            this.bord = bord;
            setOpaque(false);
            setBorder(new EmptyBorder(16, 20, 18, 20));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(new Color(20, 30, 60, 12));
            g2.fillRoundRect(1, 3, getWidth() - 3, getHeight() - 3, 18, 18);
            g2.setColor(fond);
            g2.fillRoundRect(0, 0, getWidth() - 2, getHeight() - 3, 18, 18);
            g2.setColor(bord);
            g2.drawRoundRect(0, 0, getWidth() - 3, getHeight() - 4, 18, 18);
            g2.dispose();
        }
    }

    /** Étiquette en forme de pilule. */
    static final class Pilule extends JLabel {
        private static final long serialVersionUID = 1L;
        private Color fond;

        Pilule(String texte, Color fond, Color texteCouleur) {
            super(texte);
            this.fond = fond;
            setForeground(texteCouleur);
            setFont(police(Font.BOLD, 12f));
            setBorder(new EmptyBorder(5, 14, 5, 14));
            setOpaque(false);
        }

        void regler(String texte, Color nouveauFond, Color texteCouleur) {
            setText(texte);
            fond = nouveauFond;
            setForeground(texteCouleur);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(fond);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Barre de progression arrondie. */
    static final class Barre extends JComponent {
        private static final long serialVersionUID = 1L;
        private double ratio = 0;
        private Color couleur = BLEU;

        Barre() {
            setPreferredSize(new Dimension(100, 10));
        }

        void regler(double nouveauRatio, Color nouvelleCouleur) {
            ratio = Math.max(0, Math.min(1, nouveauRatio));
            couleur = nouvelleCouleur;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(new Color(0xE4E8EE));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            int w = (int) Math.round(getWidth() * ratio);
            if (w > 0) {
                g2.setColor(couleur);
                g2.fillRoundRect(0, 0, Math.max(w, getHeight()), getHeight(), getHeight(), getHeight());
            }
            g2.dispose();
        }
    }

    /** Anneau de progression avec un pourcentage au centre. */
    static final class Anneau extends JComponent {
        private static final long serialVersionUID = 1L;
        private double ratio = 0;
        private String texte = "0%";

        Anneau() {
            setPreferredSize(new Dimension(150, 150));
        }

        void regler(double nouveauRatio, String nouveauTexte) {
            ratio = Math.max(0, Math.min(1, nouveauRatio));
            texte = nouveauTexte;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            int d = Math.min(getWidth(), getHeight()) - 20;
            int x = (getWidth() - d) / 2;
            int y = (getHeight() - d) / 2;
            g2.setStroke(new BasicStroke(13f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(new Color(0xE2E8F0));
            g2.drawOval(x, y, d, d);
            if (ratio > 0) {
                g2.setColor(ratio >= 0.5 ? VERT : ORANGE);
                g2.draw(new Arc2D.Double(x, y, d, d, 90, -360 * ratio, Arc2D.OPEN));
            }
            g2.setColor(TEXTE);
            g2.setFont(police(Font.BOLD, 28f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(texte, (getWidth() - fm.stringWidth(texte)) / 2,
                    getHeight() / 2 + fm.getAscent() / 2 - 4);
            g2.dispose();
        }
    }

    /** Bouton arrondi : plein, ou « contour » (fond blanc, bord et texte de la couleur). */
    static final class Bouton extends JButton {
        private static final long serialVersionUID = 1L;
        private final Color couleur;
        private final boolean contour;

        Bouton(String texte, Color couleur, boolean contour) {
            super(texte);
            this.couleur = couleur;
            this.contour = contour;
            setFont(police(Font.BOLD, 13f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(160, 38));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            boolean actif = isEnabled();
            Color base = actif ? couleur : new Color(0xB0BEC5);
            Color pose = getModel().isPressed() ? base.darker() : getModel().isRollover() && actif ? base.brighter() : base;
            if (contour) {
                g2.setColor(getModel().isRollover() && actif ? new Color(0xF1F5FD) : Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.setColor(actif ? couleur : base);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g2.setColor(pose);
            } else {
                g2.setColor(pose);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.setColor(Color.WHITE);
            }
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    /** Entrée du menu latéral : icône + texte, fond bleu quand elle est active. */
    static final class ItemMenu extends JButton {
        private static final long serialVersionUID = 1L;
        private final Icone icone;
        private boolean actif = false;

        ItemMenu(String texte, Icone icone) {
            super(texte);
            this.icone = icone;
            setFont(police(Font.PLAIN, 14f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setHorizontalAlignment(LEFT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(200, 44));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        }

        void setActif(boolean valeur) {
            actif = valeur;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            if (actif) {
                g2.setColor(BLEU);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            } else if (getModel().isRollover()) {
                g2.setColor(MARINE_SURVOL);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            }
            Color c = actif ? Color.WHITE : new Color(0xC9D3E6);
            dessiner(g2, icone, 14, (getHeight() - 22) / 2f, 22, c);
            g2.setFont(actif ? police(Font.BOLD, 14f) : getFont());
            g2.setColor(c);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), 48, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    /** Une réponse possible d'une question : lettre dans un cercle + texte, ligne sélectionnable. */
    static final class OptionReponse extends JButton {
        private static final long serialVersionUID = 1L;
        private final String lettre;
        private boolean choisie = false;

        OptionReponse(String lettre) {
            this.lettre = lettre;
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setHorizontalAlignment(LEFT);
            setFont(police(Font.PLAIN, 15f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(300, 54));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));
        }

        void setChoisie(boolean valeur) {
            choisie = valeur;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            boolean survol = getModel().isRollover() && isEnabled();
            g2.setColor(choisie ? new Color(0xEAF1FF) : survol ? new Color(0xF6F8FC) : Color.WHITE);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g2.setStroke(new BasicStroke(choisie ? 2f : 1f));
            g2.setColor(choisie ? BLEU : BORDURE);
            g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 14, 14);
            int d = 28;
            int cy = (getHeight() - d) / 2;
            g2.setColor(choisie ? BLEU : new Color(0xE9EDF3));
            g2.fillOval(14, cy, d, d);
            g2.setFont(police(Font.BOLD, 13f));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(choisie ? Color.WHITE : TEXTE);
            g2.drawString(lettre, 14 + (d - fm.stringWidth(lettre)) / 2, cy + (d - fm.getHeight()) / 2 + fm.getAscent());
            g2.setFont(getFont());
            fm = g2.getFontMetrics();
            g2.setColor(isEnabled() || choisie ? TEXTE : DISCRET);
            g2.drawString(coupe(getText(), fm, getWidth() - 70), 56, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }

        private static String coupe(String texte, FontMetrics fm, int largeur) {
            if (fm.stringWidth(texte) <= largeur) {
                return texte;
            }
            String t = texte;
            while (t.length() > 1 && fm.stringWidth(t + "...") > largeur) {
                t = t.substring(0, t.length() - 1);
            }
            return t + "...";
        }
    }

    /** Pastille numérotée du navigateur de questions. */
    static final class Numero extends JButton {
        private static final long serialVersionUID = 1L;
        private boolean repondue = false;
        private boolean courante = false;

        Numero(int n) {
            super(String.valueOf(n));
            setFont(police(Font.BOLD, 12f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(34, 34));
        }

        void regler(boolean estRepondue, boolean estCourante) {
            repondue = estRepondue;
            courante = estCourante;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(repondue ? BLEU : Color.WHITE);
            g2.fill(new Ellipse2D.Float(1, 1, getWidth() - 3, getHeight() - 3));
            g2.setStroke(new BasicStroke(courante ? 2.5f : 1f));
            g2.setColor(courante ? ORANGE : repondue ? BLEU : BORDURE);
            g2.draw(new Ellipse2D.Float(1, 1, getWidth() - 3, getHeight() - 3));
            g2.setFont(getFont());
            g2.setColor(repondue ? Color.WHITE : TEXTE);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }

    /** Illustration de la bannière : ordinateur portable, toque de diplômé, livres et plante (dessin vectoriel). */
    static final class Illustration extends JComponent {
        private static final long serialVersionUID = 1L;
        private static final float LARGEUR = 210f;
        private static final float HAUTEUR = 180f;

        Illustration() {
            setPreferredSize(new Dimension(172, 150));
            setMinimumSize(new Dimension(150, 130));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            float echelle = Math.min(getWidth() / LARGEUR, getHeight() / HAUTEUR);
            g2.translate((getWidth() - LARGEUR * echelle) / 2f, (getHeight() - HAUTEUR * echelle) / 2f);
            g2.scale(echelle, echelle);

            // tache de fond douce
            g2.setColor(new Color(0xD3E2FA));
            g2.fill(new Ellipse2D.Float(6, 112, 198, 62));

            // plante (derrière l'ordinateur)
            g2.setColor(new Color(0x2E9E5B));
            feuille(g2, 22, 92, 12, 40, -28);
            feuille(g2, 36, 84, 12, 46, 2);
            feuille(g2, 48, 94, 11, 36, 30);
            g2.setColor(new Color(0x23824A));
            feuille(g2, 30, 96, 8, 28, -8);
            g2.setColor(new Color(0x3F63D8));
            java.awt.Polygon pot = new java.awt.Polygon(new int[] {14, 56, 51, 19}, new int[] {112, 112, 140, 140}, 4);
            g2.fill(pot);
            g2.setColor(new Color(0x2F4FB8));
            g2.fill(new RoundRectangle2D.Float(12, 108, 46, 7, 4, 4));

            // ordinateur portable
            g2.setColor(new Color(0x1E2B4A));
            g2.fill(new RoundRectangle2D.Float(58, 56, 124, 82, 8, 8));
            g2.setPaint(new java.awt.GradientPaint(0, 62, new Color(0x45557A), 0, 132, new Color(0x2C3B5E)));
            g2.fill(new RoundRectangle2D.Float(65, 63, 110, 68, 4, 4));
            g2.setColor(new Color(0xCBD3E1));
            g2.fill(new RoundRectangle2D.Float(44, 136, 152, 11, 6, 6));
            g2.setColor(new Color(0xE6EBF3));
            g2.fill(new RoundRectangle2D.Float(104, 136, 40, 4, 3, 3));

            // toque de diplômé posée sur l'écran
            g2.setColor(new Color(0x15245A));
            g2.fill(new java.awt.geom.Path2D.Float() {
                private static final long serialVersionUID = 1L;
                {
                    moveTo(92, 36);
                    lineTo(92, 54);
                    quadTo(122, 70, 152, 54);
                    lineTo(152, 36);
                    closePath();
                }
            });
            g2.setColor(new Color(0x223B86));
            g2.fill(new Polygon(new int[] {122, 172, 122, 72}, new int[] {10, 28, 46, 28}, 4));
            g2.setColor(new Color(0x2F4FA8));
            g2.fill(new Polygon(new int[] {122, 172, 122}, new int[] {10, 28, 28}, 3));
            g2.setColor(new Color(0xF2B134));
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(122, 28, 164, 34);
            g2.drawLine(164, 34, 164, 52);
            g2.fill(new RoundRectangle2D.Float(161, 50, 6, 12, 3, 3));
            g2.fill(new Ellipse2D.Float(119, 25, 6, 6));

            // livres au premier plan
            livre(g2, 2, 148, 104, 15, new Color(0x3E9A6B));
            livre(g2, 10, 133, 94, 15, new Color(0xE8873A));
            g2.dispose();
        }

        /** Une feuille : ellipse pivotée autour de sa base (bx, by). */
        private static void feuille(Graphics2D g, float bx, float by, float l, float h, double angle) {
            java.awt.geom.AffineTransform ancien = g.getTransform();
            g.rotate(Math.toRadians(angle), bx, by);
            g.fill(new Ellipse2D.Float(bx - l / 2f, by - h, l, h));
            g.setTransform(ancien);
        }

        /** Un livre vu de côté : couverture colorée, tranche de pages claire à droite. */
        private static void livre(Graphics2D g, float x, float y, float l, float h, Color couverture) {
            g.setColor(couverture);
            g.fill(new RoundRectangle2D.Float(x, y, l, h, 5, 5));
            g.setColor(couverture.darker());
            g.fill(new RoundRectangle2D.Float(x, y + h - 4, l, 4, 4, 4));
            g.setColor(new Color(0xF7EEDC));
            g.fill(new RoundRectangle2D.Float(x + l - 22, y + 3, 20, h - 6, 3, 3));
            g.setColor(new Color(0xE3D5B8));
            g.drawLine((int) (x + l - 20), (int) (y + h / 2), (int) (x + l - 5), (int) (y + h / 2));
        }
    }

    /** Disque avec les initiales de l'étudiant. */
    static final class Avatar extends JComponent {
        private static final long serialVersionUID = 1L;
        private String initiales = "?";

        Avatar() {
            setPreferredSize(new Dimension(46, 46));
        }

        void setInitiales(String texte) {
            initiales = texte;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = lisse(g);
            g2.setColor(new Color(0xD7E3F8));
            g2.fillOval(0, 0, getWidth() - 1, getHeight() - 1);
            g2.setColor(BLEU);
            g2.setFont(police(Font.BOLD, 16f));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(initiales, (getWidth() - fm.stringWidth(initiales)) / 2,
                    (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g2.dispose();
        }
    }
}
