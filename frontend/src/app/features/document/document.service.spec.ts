import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { API_BASE } from '../../core/api';
import { DocumentService, nomDuFichierServi } from './document.service';

describe('DocumentService', () => {
  let service: DocumentService;
  let serveur: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(DocumentService);
    serveur = TestBed.inject(HttpTestingController);
  });

  it("ANO-F-006 : le dépôt transmet l'objet et la date du document (POST /documents)", () => {
    const fichier = new File(['x'], 'facture.pdf', { type: 'application/pdf' });
    service.upload(fichier, 't1', '', null, [], null, undefined,
      { objet: '  Maintenance annuelle ', dateDocument: '2026-03-12' }).subscribe();
    const req = serveur.expectOne(r => r.method === 'POST' && r.url === `${API_BASE}/documents`);
    const corps = req.request.body as FormData;
    expect(corps.get('objet')).toBe('Maintenance annuelle');
    expect(corps.get('dateDocument')).toBe('2026-03-12');
    req.flush({ id: 'd1' });
  });

  it("n'envoie ni objet vide ni date absente : le serveur applique la date du dépôt", () => {
    const fichier = new File(['x'], 'facture.pdf', { type: 'application/pdf' });
    service.upload(fichier, 't1', '', null, [], null, undefined, { objet: '  ', dateDocument: null }).subscribe();
    const corps = serveur.expectOne(`${API_BASE}/documents`).request.body as FormData;
    expect(corps.has('objet')).toBe(false);
    expect(corps.has('dateDocument')).toBe(false);
  });

  it('document archivé : la copie PDF/A servie par le serveur est enregistrée en .pdf, pas en .docx', () => {
    const noms: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { noms.push(this.download); });
    const creer = URL.createObjectURL, revoquer = URL.revokeObjectURL;
    URL.createObjectURL = () => 'blob:essai';
    URL.revokeObjectURL = () => undefined;
    try {
      service.telechargerEtEnregistrer({ id: 'd1', fileName: 'Note.docx', name: 'Note', extension: 'docx' }).subscribe();
      serveur.expectOne(`${API_BASE}/documents/d1/download`).flush(new Blob(['%PDF']), {
        headers: { 'Content-Disposition': `attachment; filename="Note.pdf"; filename*=UTF-8''Note.pdf` },
      });
    } finally {
      URL.createObjectURL = creer;
      URL.revokeObjectURL = revoquer;
    }
    expect(noms).toEqual(['Note.pdf']);
  });

  it("nom enregistré : celui de la fiche ; seule l'extension suit le fichier servi", () => {
    const note = { id: 'd1', fileName: 'Marché v1.2 été.docx', extension: 'docx' };
    const entete = (nom: string) => `attachment; filename="x"; filename*=UTF-8''${encodeURIComponent(nom)}`;
    expect(nomDuFichierServi(note, entete('Marché v1.2 été.pdf'))).toBe('Marché v1.2 été.pdf');
    expect(nomDuFichierServi(note, entete('MARCHE_2026.DOCX'))).toBe('Marché v1.2 été.docx');   // même format
    expect(nomDuFichierServi(note, null)).toBe('Marché v1.2 été.docx');                       // sans en-tête
    expect(nomDuFichierServi({ id: 'd1' }, entete('Note.pdf'))).toBe('document-d1.pdf');      // fiche pas encore chargée
  });
});
