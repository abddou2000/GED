import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { ApercuDocument, DocumentApercu } from './apercu-document';

/** Remarque MMED du 23/12/2026 : voir un document sans entrer dans sa fiche. */
describe('ApercuDocument', () => {
  let serveur: HttpTestingController;
  const fermer = vi.fn();
  const VERSIONS = [
    { id: 'v2', fileName: 'rc-v2.pdf', observation: null, principale: false, sizeLabel: '2 Ko', createdAt: '' },
    { id: 'v1', fileName: 'rc.pdf', observation: null, principale: true, sizeLabel: '1 Ko', createdAt: '' },
  ] as unknown as DocumentApercu['versions'];

  function ouvrir(versions = VERSIONS): ComponentFixture<ApercuDocument> {
    const data: DocumentApercu = { id: 'd1', name: 'RC', fileName: 'rc.pdf', extension: 'pdf', versions };
    TestBed.configureTestingModule({
      imports: [ApercuDocument],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: data }, { provide: MatDialogRef, useValue: { close: fermer } }],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ApercuDocument);
    f.detectChanges();
    return f;
  }

  beforeEach(() => {
    fermer.mockReset();
    URL.createObjectURL = vi.fn(() => 'blob:apercu');
    URL.revokeObjectURL = vi.fn();
  });

  it('affiche la version courante, puis libère le contenu à la fermeture', () => {
    const f = ouvrir();
    const el: HTMLElement = f.nativeElement;
    expect(el.textContent).toContain("Ouverture de l'aperçu");
    serveur.expectOne(`${API_BASE}/versions/v1/apercu`).flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    f.detectChanges();
    const cadre = el.querySelector('iframe')!;
    expect(cadre.getAttribute('src')).toBe('blob:apercu#navpanes=0');
    expect(cadre.title).toBe('Aperçu de RC');
    f.destroy();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:apercu');
  });

  it('ligne sans versions : la fiche les donne', () => {
    ouvrir([]);
    serveur.expectOne(`${API_BASE}/documents/d1`).flush({ id: 'd1', versions: VERSIONS });
    serveur.expectOne(`${API_BASE}/versions/v1/apercu`);
  });

  it("format sans aperçu : renvoie au téléchargement ; panne : le dit", () => {
    let f = ouvrir();
    serveur.expectOne(`${API_BASE}/versions/v1/apercu`).flush(new Blob(), { status: 415, statusText: 'Format' });
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Aperçu indisponible pour ce format');
    TestBed.resetTestingModule();
    f = ouvrir();
    serveur.expectOne(`${API_BASE}/versions/v1/apercu`).flush(new Blob(), { status: 500, statusText: 'Panne' });
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Aperçu impossible');
  });

  it('« Ouvrir la fiche » ferme la fenêtre et mène à la fiche', () => {
    const f = ouvrir();
    const aller = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    (f.nativeElement.querySelector('button.ouvrir-fiche') as HTMLButtonElement).click();
    expect(fermer).toHaveBeenCalled();
    expect(aller).toHaveBeenCalledWith(['/televerser', 'd1']);
  });
});
