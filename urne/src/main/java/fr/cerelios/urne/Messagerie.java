package fr.cerelios.urne;

import java.io.IOException;

/** Envoi d'un mail à un salarié. */
public interface Messagerie {

    /**
     * Envoie {@code corps} à {@code adresse}.
     *
     * @throws IOException si le mail n'a pas pu partir
     */
    void envoyer(String adresse, String sujet, String corps) throws IOException;
}
