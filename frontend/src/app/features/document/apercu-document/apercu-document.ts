import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialog, MatDialogConfig, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { of, switchMap, throwError } from 'rxjs';
import { NotifyService } from '../../../core/notify.service';
import { DocumentItem } from '../document.model';
import { DocumentService, messageErreurTelechargement } from '../document.service';
import { LecteurMedia } from '../lecteur-media/lecteur-media';

/** Ce que la fenêtre d'aperçu doit connaître du document. */
export type DocumentApercu = Pick<DocumentItem, 'id' | 'name' | 'fileName' | 'extension' | 'versions'>;

/**
 * Aperçu d'un document dans une fenêtre, par-dessus la liste (remarque MMED du
 * 23/12/2026) : on regarde le contenu sans ouvrir la fiche ni quitter le
 * dossier. Affiche la version courante ; un format sans aperçu renvoie au
 * téléchargement.
 */
@Component({
  selector: 'app-apercu-document',
  imports: [MatDialogModule, MatButtonModule, MatIconModule, LecteurMedia],
  template: `
    <div class="tete">
      <h2 class="titre"><mat-icon svgIcon="eye"></mat-icon><span>{{ doc.name }}</span></h2>
      <div class="actions">
        <button mat-button type="button" class="ouvrir-fiche" (click)="ouvrirFiche()">
          <mat-icon svgIcon="folder-open"></mat-icon> Ouvrir la fiche
        </button>
        <button mat-button type="button" class="telecharger" (click)="telecharger()" [disabled]="telechargement()">
          <mat-icon svgIcon="download"></mat-icon> Télécharger
        </button>
        <button mat-button type="button" class="fermer" mat-dialog-close cdkFocusInitial>
          <mat-icon svgIcon="close"></mat-icon> Fermer
        </button>
      </div>
    </div>
    <div class="corps">
      @switch (etat()) {
        @case ('chargement') { <p class="etat">Ouverture de l'aperçu…{{ avancement() }}</p> }
        @case ('ouvert') { <iframe class="cadre" [src]="url()" [title]="'Aperçu de ' + doc.name"></iframe> }
        @case ('media') { <app-lecteur-media [src]="href!" [type]="type" [titre]="'Aperçu de ' + doc.name"></app-lecteur-media> }
        @case ('indisponible') { <p class="etat">Aperçu indisponible pour ce format : utilisez « Télécharger ».</p> }
        @case ('erreur') { <p class="etat">Aperçu impossible. Réessayez dans un instant.</p> }
      }
    </div>`,
  styles: [`
    :host { display: flex; flex-direction: column; height: 100%; }
    .tete { flex: 0 0 auto; display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap;
            padding: 8px 12px 8px 20px; border-bottom: 1px solid var(--line, #e3e7ee); }
    .titre { display: flex; align-items: center; gap: 10px; min-width: 0; margin: 0; font-size: 16px; font-weight: 600; }
    .titre span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .actions { display: flex; flex-wrap: wrap; gap: 4px; }
    .corps { flex: 1 1 auto; min-height: 0; background: #f4f5f7; }
    .cadre { display: block; width: 100%; height: 100%; border: 0; }
    .etat { margin: 0; padding: 32px 20px; text-align: center; color: var(--ink-soft); }
  `],
})
export class ApercuDocument implements OnInit, OnDestroy {
  protected readonly doc = inject<DocumentApercu>(MAT_DIALOG_DATA);
  private readonly ref = inject(MatDialogRef<ApercuDocument>);
  private readonly service = inject(DocumentService);
  private readonly assainisseur = inject(DomSanitizer);
  private readonly notify = inject(NotifyService);
  private readonly router = inject(Router);

  protected readonly etat = signal<'chargement' | 'ouvert' | 'media' | 'indisponible' | 'erreur'>('chargement');
  protected readonly url = signal<SafeResourceUrl | null>(null);
  protected readonly telechargement = signal(false);
  /** « 45 % », montré pour un fichier lourd seulement. */
  protected readonly avancement = signal('');
  protected href: string | null = null;
  protected type = '';
  private detruit = false;

  /** Ouvre l'aperçu au-dessus de l'écran courant. */
  static ouvrir(dialog: MatDialog, doc: DocumentApercu): MatDialogRef<ApercuDocument> {
    const config: MatDialogConfig<DocumentApercu> = {
      data: doc, width: '1100px', maxWidth: '96vw', height: '92vh', maxHeight: '92vh', ariaLabel: `Aperçu de ${doc.name}`,
    };
    return dialog.open(ApercuDocument, config);
  }

  ngOnInit(): void {
    // Les listes portent les versions ; à défaut (ligne partielle), la fiche les donne.
    const versions = this.doc.versions?.length ? of(this.doc.versions)
      : this.service.get(this.doc.id).pipe(switchMap(d => of(d.versions ?? [])));
    versions.pipe(switchMap(vs => {
      const v = vs.find(x => x.principale) ?? vs[0];
      return v ? this.service.apercu(v.id, (recus, total) => this.suivre(recus, total)) : throwError(() => new HttpErrorResponse({ status: 415 }));
    })).subscribe({
      next: blob => {
        if (this.detruit) return;
        this.href = URL.createObjectURL(blob);
        this.type = blob.type;
        if (LecteurMedia.gere(blob.type)) { this.etat.set('media'); return; }
        // Volet des miniatures refermé : la page garde toute la largeur.
        this.url.set(this.assainisseur.bypassSecurityTrustResourceUrl(`${this.href}#navpanes=0`));
        this.etat.set('ouvert');
      },
      error: (e: HttpErrorResponse) => this.etat.set(e.status === 415 || e.status === 503 ? 'indisponible' : 'erreur'),
    });
  }

  private suivre(recus: number, total: number): void {
    if (total > 5 * 1024 * 1024) this.avancement.set(` ${Math.round(100 * recus / total)} %`);
  }

  protected ouvrirFiche(): void {
    this.ref.close();
    this.router.navigate(['/televerser', this.doc.id]);
  }

  protected telecharger(): void {
    if (this.telechargement()) return;
    this.telechargement.set(true);
    this.service.telechargerEtEnregistrer(this.doc).subscribe({
      next: () => this.telechargement.set(false),
      error: (e: HttpErrorResponse) => {
        this.telechargement.set(false);
        const message = messageErreurTelechargement(e);
        if (message) this.notify.error(message);
      },
    });
  }

  ngOnDestroy(): void {
    this.detruit = true;
    if (this.href) URL.revokeObjectURL(this.href);
  }
}
