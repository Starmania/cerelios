package fr.cerelios.urne;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Properties;

/**
 * Envoi des mails par un serveur SMTP. Le mot de passe du compte SMTP est lu dans la variable
 * d'environnement {@code CERELIOS_SMTP_MDP}, sinon dans la propriété {@code cerelios.smtp.mdp} du
 * fichier de configuration : jamais dans la ligne de commande, que tout utilisateur peut lire.
 */
public final class MessagerieSmtp implements Messagerie {

    /**
     * Réglages du serveur SMTP. {@code utilisateur} vide : pas d'authentification. {@code tls} : la
     * connexion passe en TLS (STARTTLS) avant l'envoi, et le certificat du serveur est vérifié.
     */
    public record Reglages(String hote, int port, String utilisateur, String motDePasse, String expediteur,
            boolean tls) {

        public Reglages {
            Objects.requireNonNull(hote, "hote");
            Objects.requireNonNull(utilisateur, "utilisateur");
            Objects.requireNonNull(motDePasse, "motDePasse");
            Objects.requireNonNull(expediteur, "expediteur");
        }

        /** N'affiche pas le mot de passe. */
        @Override
        public String toString() {
            return "Reglages[" + utilisateur + "@" + hote + ":" + port + ", tls=" + tls + "]";
        }

        /**
         * Réglages lus dans les propriétés {@code cerelios.smtp.*} : {@code hote} (obligatoire),
         * {@code port} (587), {@code utilisateur}, {@code expediteur} (l'utilisateur par défaut) et
         * {@code tls} (vrai).
         *
         * @throws IllegalStateException si {@code cerelios.smtp.hote} manque
         */
        public static Reglages depuisLesProprietes() {
            String hote = System.getProperty("cerelios.smtp.hote", "");
            if (hote.isBlank()) {
                throw new IllegalStateException("Serveur de mail manquant : -Dcerelios.smtp.hote=...");
            }
            String utilisateur = System.getProperty("cerelios.smtp.utilisateur", "");
            String expediteur = System.getProperty("cerelios.smtp.expediteur", utilisateur);
            if (expediteur.isBlank()) {
                expediteur = "cerelios@" + hote;
            }
            String motDePasse = Objects.requireNonNullElse(System.getenv("CERELIOS_SMTP_MDP"),
                    System.getProperty("cerelios.smtp.mdp", ""));
            return new Reglages(hote, Integer.getInteger("cerelios.smtp.port", 587), utilisateur, motDePasse,
                    expediteur, Boolean.parseBoolean(System.getProperty("cerelios.smtp.tls", "true")));
        }
    }

    private final Reglages reglages;
    private final Session session;

    public MessagerieSmtp(Reglages reglages) {
        this.reglages = Objects.requireNonNull(reglages, "reglages");
        Properties proprietes = new Properties();
        proprietes.put("mail.smtp.host", reglages.hote());
        proprietes.put("mail.smtp.port", String.valueOf(reglages.port()));
        proprietes.put("mail.smtp.connectiontimeout", "10000");
        proprietes.put("mail.smtp.timeout", "10000");
        proprietes.put("mail.smtp.writetimeout", "10000");
        if (reglages.tls()) {
            // Le mail contient un mot de passe : pas d'envoi en clair si le serveur refuse TLS.
            proprietes.put("mail.smtp.starttls.enable", "true");
            proprietes.put("mail.smtp.starttls.required", "true");
            proprietes.put("mail.smtp.ssl.checkserveridentity", "true");
        }
        Authenticator authentificateur = null;
        if (!reglages.utilisateur().isEmpty()) {
            proprietes.put("mail.smtp.auth", "true");
            authentificateur = new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(reglages.utilisateur(), reglages.motDePasse());
                }
            };
        }
        session = Session.getInstance(proprietes, authentificateur);
    }

    @Override
    public void envoyer(String adresse, String sujet, String corps) throws IOException {
        try {
            MimeMessage mail = new MimeMessage(session);
            mail.setFrom(new InternetAddress(reglages.expediteur()));
            mail.setRecipient(Message.RecipientType.TO, new InternetAddress(adresse, true));
            mail.setSubject(sujet, StandardCharsets.UTF_8.name());
            mail.setText(corps, StandardCharsets.UTF_8.name());
            Transport.send(mail);
        } catch (MessagingException e) {
            // Le message de l'exception ne contient que l'adresse et la raison, jamais le corps.
            throw new IOException("Envoi du mail à " + adresse + " impossible : " + e.getMessage(), e);
        }
    }
}
