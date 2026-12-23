import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectorRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog, MatDialogConfig, MatDialogRef } from '@angular/material/dialog';
import { MatIconRegistry } from '@angular/material/icon';
import { DomSanitizer } from '@angular/platform-browser';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../../../core/auth.service';
import { GED_ICONS } from '../../../core/ged-icons';
import { WorkSpace } from '../workspace.model';
import { WorkspaceService } from '../workspace.service';
import { DeplacerDossier } from '../deplacer-dossier/deplacer-dossier';
import { WorkspaceList } from './workspace-list';

/**
 * Liste des espaces : chaque action ne paraît qu'à qui détient la permission
 * que le serveur exige (comme la fiche, ANO-F-018) — Archiver (ARCHIVER),
 * Supprimer et Restaurer (SUPPRIMER), Déplacer sous… (DEPLACER ; la racine :
 * GERER_ESPACES), Créer un sous-dossier (GERER_ESPACES).
 */
describe('WorkspaceList — actions selon les permissions', () => {
  const ESPACE: WorkSpace = {
    id: 'w1', name: 'QA2 Projets', code: 'PRJ', description: null, status: 'ACTIF', owner: null, parent: null,
    workflow: null, childrenCount: 0, usageEspace: 'METIER',
  };
  const DOSSIER: WorkSpace = { ...ESPACE, id: 'w5', name: 'Marché 12', code: 'M12', parent: { id: 'm25', label: '2025' } };
  let corbeille = false;
  let lignes: WorkSpace[] = [ESPACE];

  beforeEach(() => {
    corbeille = false;
    lignes = [ESPACE];
    TestBed.configureTestingModule({
      imports: [WorkspaceList],
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations(),
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
        { provide: WorkspaceService, useValue: {
          dossiersDeplies: signal(new Set<string>()),
          list: () => of({ content: lignes, total: lignes.length, page: 0, size: 50, totalPages: 1 }),
          trashed: () => of({ content: corbeille ? [ESPACE] : [], total: 1, page: 0, size: 50, totalPages: 1 }),
          tree: () => of([{ id: 'w1', name: 'QA2 Projets', status: 'ACTIF', parentId: null, children: [] },
            { id: 'w2', name: 'QA2 Partage', status: 'ACTIF', parentId: null, children: [] },
            { id: 'w4', name: 'Passage', status: null, parentId: null, passage: true, children: [] }]),
          forSelect: () => of([{ id: 'w1', name: 'QA2 Projets' }, { id: 'w2', name: 'QA2 Partage' },
            { id: 'w3', name: 'QA2 Désactivé' }, { id: 'm25', name: '2025', chemin: 'Marchés › 2025' }]),
        } },
      ],
    });
    const registre = TestBed.inject(MatIconRegistry);
    const assainisseur = TestBed.inject(DomSanitizer);
    for (const { name, svg } of GED_ICONS) registre.addSvgIconLiteral(name, assainisseur.bypassSecurityTrustHtml(svg));
  });

  afterEach(() => document.querySelector('.cdk-overlay-container')?.replaceChildren());

  function identite(permissions: string[]): void {
    TestBed.inject(AuthService).utilisateur.set({
      id: 'u', identifiant: 'nidrissi', employeId: 'e', fullName: 'N. Idrissi', email: null, direction: null,
      roles: ['UTILISATEUR'], permissions,
    });
  }

  function ouvrir(vue: 'table' | 'tree'): ComponentFixture<WorkspaceList> {
    const f = TestBed.createComponent(WorkspaceList);
    f.detectChanges();
    f.componentInstance.setView(vue);
    f.detectChanges();
    return f;
  }

  /** Coche la ligne de la corbeille (la sélection n'est pas un signal : la vue est marquée à revoir). */
  function cocher(f: ComponentFixture<WorkspaceList>): void {
    f.componentInstance.selection.select(f.componentInstance.dataSource.data[0]);
    f.debugElement.injector.get(ChangeDetectorRef).markForCheck();
    f.detectChanges();
  }

  /** Libellés (info-bulles) des boutons d'action d'une ligne du tableau. */
  function actionsTableau(f: ComponentFixture<WorkspaceList>): string[] {
    return [...(f.nativeElement as HTMLElement).querySelectorAll('td.c-act button')]
      .map(b => b.getAttribute('aria-label') ?? '');
  }

  /** Entrées du menu d'actions d'un nœud de l'arborescence. */
  function actionsArbre(f: ComponentFixture<WorkspaceList>): string[] {
    ((f.nativeElement as HTMLElement).querySelector('.tdots') as HTMLElement).click();
    f.detectChanges();
    return [...document.querySelectorAll('.cdk-overlay-container .mat-mdc-menu-item')]
      .map(b => b.textContent?.trim() ?? '');
  }

  it('Utilisateur standard (Consulter, Déposer, Modifier) : « Ouvrir le dossier » et, dans l\'arbre, « Déposer un fichier »', () => {
    identite(['CONSULTER', 'DEPOSER', 'MODIFIER']);
    expect(actionsTableau(ouvrir('table'))).toEqual(['Ouvrir le dossier']);
    // Évolution du 14/12/2026 : déposer depuis le menu du dossier dans l'arbre.
    expect(actionsArbre(ouvrir('tree'))).toEqual(['Ouvrir le dossier', 'Déposer un fichier']);
  });

  it('Consultation seule : pas de « Déposer un fichier »', () => {
    identite(['CONSULTER']);
    expect(actionsArbre(ouvrir('tree'))).toEqual(['Ouvrir le dossier']);
  });

  it('Archiver, Supprimer et Déplacer paraissent avec leur permission, sans la gestion des espaces', () => {
    identite(['CONSULTER', 'ARCHIVER', 'SUPPRIMER', 'DEPLACER']);
    expect(actionsTableau(ouvrir('table'))).toEqual(['Ouvrir le dossier', 'Archiver/Désarchiver', 'Supprimer']);
    const f = ouvrir('tree');
    expect(actionsArbre(f)).toEqual(['Ouvrir le dossier', 'Archiver / Désarchiver', 'Déplacer sous…', 'Supprimer']);
    // Fenêtre de déplacement : le dossier et les destinations ; pas la racine (gestion des
    // espaces), ni un dossier désactivé (w3) : absent de l'arbre, ce qu'on y range en sortirait.
    const ouvrirFenetre = vi.spyOn(f.debugElement.injector.get(MatDialog), 'open')
      .mockReturnValue({ afterClosed: () => of(false) } as MatDialogRef<unknown>);
    (document.querySelector('.cdk-overlay-container .act-deplacer') as HTMLElement).click();
    expect(ouvrirFenetre.mock.calls[0][0]).toBe(DeplacerDossier);
    expect((ouvrirFenetre.mock.calls[0][1] as MatDialogConfig).data).toEqual({
      dossier: expect.objectContaining({ id: 'w1' }), racine: false,
      dossiers: [{ id: 'w1', name: 'QA2 Projets' }, { id: 'w2', name: 'QA2 Partage' }],
    });
  });

  it('la gestion des espaces fait paraître « Créer un sous-dossier » et « Modifier »', () => {
    identite(['GERER_ESPACES']);
    expect(actionsArbre(ouvrir('tree'))).toEqual(
      ['Ouvrir le dossier', 'Créer un sous-dossier', 'Modifier', 'Déplacer sous…']);
  });

  it('tableau : « Dossier parent » par son chemin complet, « Racine » pour un espace (MMED, 23/12/2026)', () => {
    lignes = [ESPACE, DOSSIER];
    identite(['CONSULTER']);
    expect([...(ouvrir('table').nativeElement as HTMLElement).querySelectorAll('td.mat-column-parent')]
      .map(c => c.textContent?.trim())).toEqual(['Racine', 'Marchés › 2025']);
  });

  it('corbeille : « Restaurer » (un par un ou par lot) réservé à SUPPRIMER', () => {
    corbeille = true;
    identite(['CONSULTER']);
    let f = ouvrir('table');
    f.componentInstance.corbeilleView.set(true);
    f.componentInstance.load();
    f.detectChanges();
    expect(actionsTableau(f)).toEqual([]);
    cocher(f);
    expect(f.nativeElement.querySelector('button.bulk')).toBeNull();
    f.destroy();

    identite(['SUPPRIMER']);
    f = ouvrir('table');
    f.componentInstance.corbeilleView.set(true);
    f.componentInstance.load();
    f.detectChanges();
    expect(actionsTableau(f)).toEqual(['Restaurer']);
    cocher(f);
    expect(f.nativeElement.querySelector('button.bulk')).toBeTruthy();
  });
});
