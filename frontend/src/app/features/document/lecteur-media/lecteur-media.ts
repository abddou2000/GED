import { Component, computed, input, signal } from '@angular/core';

/**
 * Image ou vidéo dans un aperçu (remarque MMED du 23/12/2026).
 *
 * L'image tient entière dans la fenêtre ; un clic la montre en taille réelle, pour lire un
 * scan. Les navigateurs lisent les MP4, MOV et WebM courants ; un fichier codé autrement
 * (HEVC d'un téléphone, par exemple) renvoie au téléchargement.
 */
@Component({
  selector: 'app-lecteur-media',
  template: `
    @if (illisible()) {
      <p class="etat">Ce navigateur ne sait pas {{ video() ? 'lire cette vidéo' : 'afficher cette image' }} : utilisez « Télécharger ».</p>
    } @else if (video()) {
      <video controls preload="metadata" [src]="src()" [attr.aria-label]="titre()" (error)="illisible.set(true)"></video>
    } @else {
      <button type="button" class="loupe" [class.agrandie]="agrandie()" (click)="agrandie.set(!agrandie())"
              [attr.aria-label]="agrandie() ? 'Voir l’image entière' : 'Agrandir l’image'">
        <img [src]="src()" [alt]="titre()" (error)="illisible.set(true)">
      </button>
    }`,
  styles: [`
    :host { display: block; width: 100%; height: 100%; overflow: auto; background: #1b1d21; }
    video, .loupe { display: block; width: 100%; height: 100%; }
    .loupe { padding: 0; border: 0; background: none; cursor: zoom-in; }
    .loupe img { display: block; width: 100%; height: 100%; object-fit: contain; }
    .loupe.agrandie { width: auto; height: auto; cursor: zoom-out; }
    .loupe.agrandie img { width: auto; height: auto; max-width: none; }
    .etat { margin: 0; padding: 32px 20px; min-height: 100%; text-align: center; background: #f4f5f7; color: var(--ink-soft); }
  `],
})
export class LecteurMedia {
  /** URL locale (blob) du fichier déchiffré. */
  readonly src = input.required<string>();
  /** Type servi par l'API : « image/jpeg », « video/mp4 »… */
  readonly type = input.required<string>();
  readonly titre = input('');
  protected readonly video = computed(() => this.type().startsWith('video/'));
  protected readonly agrandie = signal(false);
  protected readonly illisible = signal(false);

  /** Ce fichier s'affiche-t-il ici plutôt que dans le visionneur du navigateur ? */
  static gere(type: string): boolean {
    return type.startsWith('image/') || type.startsWith('video/');
  }
}
