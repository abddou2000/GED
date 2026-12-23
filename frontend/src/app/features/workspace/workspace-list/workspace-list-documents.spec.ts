import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog, MatDialogConfig, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { API_BASE } from '../../../core/api';
import { GED_ICONS } from '../../../core/ged-icons';
import { ApercuDocument } from '../../document/apercu-document/apercu-document';
import { WorkspaceList } from './workspace-list';

/**
 * Remarques MMED du 23/12/2026 : dans l'arbre, un document se voyait sans
 * pouvoir s'ouvrir ni se regarder ; il fallait le rechercher dans l'onglet
 * Documents.
 */
describe('WorkspaceList — documents de l’arbre', () => {
  let serveur: HttpTestingController;
  const ARBRE = [{ id: 'w1', name: "Appels d'offres", status: 'ACTIF', parentId: null, children: [
    { id: 'w2', name: '2025', status: 'ACTIF', parentId: 'w1', children: [] }] }];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [WorkspaceList],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } }],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
    serveur = TestBed.inject(HttpTestingController);
  });

  function ouvrir(): ComponentFixture<WorkspaceList> {
    const f = TestBed.createComponent(WorkspaceList);
    f.detectChanges();
    serveur.expectOne(`${API_BASE}/workspaces/tree`).flush(ARBRE);
    serveur.expectOne(`${API_BASE}/workspaces/for-select`).flush([]);
    f.detectChanges();
    return f;
  }

  const documentsDe = (dossier: string, nom: string) =>
    serveur.expectOne(r => r.url === `${API_BASE}/documents` && r.params.get('workspaceId') === dossier)
      .flush({ content: [{ id: `doc-${dossier}`, name: nom, fileName: `${nom}.pdf`, typeDocument: null, sizeLabel: '1 Ko' }],
        total: 1, page: 0, size: 200, totalPages: 1 });

  function deplier(f: ComponentFixture<WorkspaceList>, nom: string): void {
    ((f.nativeElement as HTMLElement).querySelector(`.texp[aria-label="Déplier ${nom}"]`) as HTMLButtonElement).click();
    f.detectChanges();
  }

  it("le nom du document ouvre sa fiche ; l'œil ouvre l'aperçu sans quitter l'arbre", () => {
    const f = ouvrir();
    deplier(f, "Appels d'offres");
    documentsDe('w1', 'RC');
    f.detectChanges();
    const ligne = (f.nativeElement as HTMLElement).querySelector('.tdoc')!;
    const lien = ligne.querySelector('a.lien-document') as HTMLAnchorElement;
    expect(lien.textContent).toBe('RC');
    expect(lien.getAttribute('href')).toBe('/televerser/doc-w1');

    const ouvrirFenetre = vi.spyOn(f.debugElement.injector.get(MatDialog), 'open').mockReturnValue({} as MatDialogRef<unknown>);
    (ligne.querySelector('button.apercu') as HTMLButtonElement).click();
    expect(ouvrirFenetre.mock.calls[0][0]).toBe(ApercuDocument);
    expect((ouvrirFenetre.mock.calls[0][1] as MatDialogConfig).data).toMatchObject({ id: 'doc-w1', name: 'RC' });
    // Télécharger reste proposé.
    expect(ligne.querySelector('button.telecharger')).not.toBeNull();
  });

  it("revenir d'une fiche retrouve l'arbre déplié, documents compris", () => {
    const premier = ouvrir();
    deplier(premier, "Appels d'offres");
    documentsDe('w1', 'RC');
    premier.detectChanges();
    deplier(premier, '2025');
    documentsDe('w2', 'CPS');
    premier.destroy();

    const retour = ouvrir();
    documentsDe('w1', 'RC');
    documentsDe('w2', 'CPS');
    retour.detectChanges();
    expect([...(retour.nativeElement as HTMLElement).querySelectorAll('.tdoc .tname')].map(e => e.textContent))
      .toEqual(['CPS', 'RC']);
  });
});
