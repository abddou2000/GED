import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { Subject } from 'rxjs';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { DocumentUpload } from './document-upload';

/** ANO-F-006 : le formulaire de dépôt porte l'objet et la date du document. */
describe('DocumentUpload', () => {
  let serveur: HttpTestingController;
  const fermetures: unknown[] = [];

  beforeEach(() => {
    fermetures.length = 0;
    const ref = {
      disableClose: false,
      backdropClick: () => new Subject<MouseEvent>(),
      keydownEvents: () => new Subject<KeyboardEvent>(),
      close: (v: unknown) => fermetures.push(v),
    };
    TestBed.configureTestingModule({
      imports: [DocumentUpload],
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideNativeDateAdapter(), provideNoopAnimations(),
        { provide: MatDialogRef, useValue: ref },
      ],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  it("envoie l'objet et la date du document saisis avec le dépôt", () => {
    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    for (const r of serveur.match(() => true)) {
      if (r.request.url.endsWith('/for-select')) r.flush([{ id: 't1', name: 'Courrier' }]);   // type sans plan
      else r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    }
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    expect(el.querySelector('textarea[formcontrolname="objet"]')).toBeTruthy();
    expect(el.querySelector('input[formcontrolname="dateDocument"]')).toBeTruthy();

    const c = f.componentInstance;
    c.form.patchValue({ typeDocumentId: 't1', objet: 'Relance fournisseur', dateDocument: new Date(2026, 2, 12) });
    c.onFile({ target: { files: [new File(['x'], 'courrier.pdf', { type: 'application/pdf' })] } } as unknown as Event);
    c.submit();

    const depot = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/documents`);
    const corps = depot.request.body as FormData;
    expect(corps.get('objet')).toBe('Relance fournisseur');
    expect(corps.get('dateDocument')).toBe('2026-03-12');
    depot.flush({ id: 'd1', statutIndexation: 'SANS_PLAN', active: true });
    expect(fermetures).toEqual([{ indexation: 'sans-plan', circuit: false }]);
  });

  /** Remarques MMED du 23/12/2026 : ZIP des concurrents, photos et vidéos, jusqu'à 200 Mo. */
  it('ZIP, photo et vidéo acceptés jusqu\'au plafond du serveur ; le reste est refusé avant l\'envoi', () => {
    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    for (const r of serveur.match(() => true)) {
      if (r.request.url.endsWith('/for-select')) {
        r.flush([{ id: 't1', name: 'Dossier concurrent', formats: ['zip', 'jpg', 'jpeg', 'mp4'], telQuel: true, tailleMaxMo: 200 }]);
      } else r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    }
    f.detectChanges();
    f.componentInstance.form.patchValue({ typeDocumentId: 't1' });
    const choisir = (nom: string, mo: number): string => {
      const fichier = new File(['x'], nom);
      Object.defineProperty(fichier, 'size', { value: mo * 1024 * 1024 });
      f.componentInstance.onFile({ target: { files: [fichier] } } as unknown as Event);
      f.detectChanges();
      return (f.nativeElement as HTMLElement).textContent!;
    };
    for (const nom of ['BID-1.zip', 'photo.JPG', 'film.mp4']) {
      const texte = choisir(nom, 190);
      expect(texte, nom).not.toContain('la limite est de');
      expect(texte, nom).not.toContain('n\'accepte que');
    }
    expect((f.nativeElement as HTMLElement).textContent).toContain('Fichier rangé tel quel');
    expect((f.nativeElement as HTMLElement).textContent).not.toContain("n'a pas de plan d'indexation");
    expect(choisir('film.mp4', 201)).toContain('la limite est de 200 Mo');
    expect(choisir('BID-1.rar', 5)).toContain('n\'accepte que les fichiers .zip, .jpg, .jpeg, .mp4');
    serveur.expectNone(r => r.url.includes('/indexation/apercu'));   // type sans plan : rien à lire
  });

  it('ZIP d\'un type à index : les index sont proposés par le nom, le fichier n\'est pas envoyé deux fois', () => {
    const f = TestBed.createComponent(DocumentUpload);
    f.detectChanges();
    const types = [{ id: 't1', name: 'Dossier concurrent', plan: 'Concurrents', formats: ['zip'], telQuel: true },
      { id: 't2', name: 'Décompte', plan: 'Décomptes', formats: ['pdf'], telQuel: false }];
    for (const r of serveur.match(() => true)) {
      if (r.request.url.endsWith('/for-select')) r.flush(types);
      else r.flush({ content: [], total: 0, page: 0, size: 0, totalPages: 0 });
    }
    f.detectChanges();
    const corps = (type: string, nom: string): FormData => {
      f.componentInstance.form.patchValue({ typeDocumentId: type });
      f.componentInstance.onFile({ target: { files: [new File(['x'], nom)] } } as unknown as Event);
      return serveur.match(r => r.url.endsWith('/indexation/apercu')).at(-1)!.request.body as FormData;
    };
    const zip = corps('t1', '02-2025_BID-1.zip');
    expect(zip.get('nomFichier')).toBe('02-2025_BID-1.zip');
    expect(zip.has('file')).toBe(false);
    expect(corps('t2', 'decompte.pdf').has('file')).toBe(true);
  });
});
