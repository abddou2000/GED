import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { API_BASE } from '../../core/api';
import { Analyse, Apercu, Critere, ValeurIndex } from './indexation.model';

@Injectable({ providedIn: 'root' })
export class IndexationService {
  private http = inject(HttpClient);
  private url = `${API_BASE}/indexation`;

  /**
   * Critères de recherche : un par index coché « indexé pour recherche »
   * (ANO-F-010). L'écran de recherche les génère, rien n'y est codé en dur.
   */
  criteres(): Observable<Critere[]> {
    return this.http.get<Critere[]>(`${this.url}/criteres`);
  }

  /** Champs à renseigner pour un document (issus du plan d'indexation de son type). */
  champs(documentId: string): Observable<Critere[]> {
    return this.http.get<Critere[]>(`${this.url}/documents/${documentId}/champs`);
  }

  /**
   * Lit le document (couche texte ou reconnaissance optique) et **propose** ses
   * valeurs d'index ; le nom du fichier sert de raccourci quand il est parlant.
   * Lecture seule : appeler cette méthode n'enregistre rien, c'est
   * `enregistrer()` qui valide, après confirmation humaine.
   */
  analyser(documentId: string): Observable<Analyse> {
    return this.http.get<Analyse>(`${this.url}/documents/${documentId}/analyse`);
  }

  /** Valeurs d'index actuellement portées par un document. */
  valeurs(documentId: string): Observable<ValeurIndex[]> {
    return this.http.get<ValeurIndex[]>(`${this.url}/documents/${documentId}`);
  }

  /** Enregistre les valeurs d'index d'un document. */
  enregistrer(documentId: string, valeurs: { indexFieldId: string; valeur: string | null }[]): Observable<ValeurIndex[]> {
    return this.http.put<ValeurIndex[]>(`${this.url}/documents/${documentId}`, { valeurs });
  }

  /**
   * Index déduits d'un nom de fichier, AVANT tout dépôt — ce que le formulaire
   * de téléversement affiche dès que l'opérateur choisit son fichier.
   *
   * Le découpage est fait par le serveur, pas ici : séparateur du plan, ordre
   * des index, contrôle de type et lecture des dates y vivent déjà. Les
   * réécrire en TypeScript les ferait diverger au premier changement de règle.
   */
  apercu(typeDocumentId: string, fichier: File, nomSeul = false): Observable<Apercu> {
    /* Le fichier accompagne la demande : le serveur en contrôle la taille et le
       type et, si la lecture du contenu est activée (demande 2), en lit les
       premières pages pour les repères des index. Il n'est PAS conservé : lu en
       mémoire puis oublié. Le dépôt reste un geste distinct.
       `nomSeul` : ZIP, photo ou vidéo, que le serveur ne lit pas ; inutile d'envoyer
       deux fois un fichier de 200 Mo. */
    const fd = new FormData();
    if (!nomSeul) fd.append('file', fichier);
    fd.append('typeDocumentId', String(typeDocumentId));
    fd.append('nomFichier', fichier.name);
    return this.http.post<Apercu>(`${API_BASE}/indexation/apercu`, fd);
  }
}
