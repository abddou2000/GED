import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { API_BASE } from '../../core/api';
import {
  DemandeRetypage, DossierDepot, JobRetypage, PageResult, SelectOption, TypeDocument, TypeDocumentRequest,
} from './type-document.model';

@Injectable({ providedIn: 'root' })
export class TypeDocumentService {
  private http = inject(HttpClient);
  private url = `${API_BASE}/type-documents`;

  list(page = 0, size = 10, search = '', sortBy = '', sortDir = 'desc'): Observable<PageResult<TypeDocument>> {
    return this.http.get<PageResult<TypeDocument>>(this.url, { params: this.params(page, size, search, sortBy, sortDir) });
  }

  /** Types proposés au dépôt ; avec `dossierId`, seulement ceux qui valent pour ce dossier. */
  forSelect(dossierId?: string | null): Observable<SelectOption[]> {
    const params: Record<string, string> = dossierId ? { dossierId } : {};
    return this.http.get<SelectOption[]>(`${this.url}/for-select`, { params });
  }

  /** Code que recevrait un nouveau type de ce libellé (aperçu pendant la saisie ; suffixe d'unicité compris). */
  codePropose(nom: string): Observable<{ code: string }> {
    return this.http.get<{ code: string }>(`${this.url}/code-propose`, { params: { nom } });
  }

  /** Dossiers où l'utilisateur peut ranger un document de ce type (périmètre du type, droit Déposer). */
  dossiersDepot(typeId: string): Observable<DossierDepot[]> {
    return this.http.get<DossierDepot[]>(`${this.url}/${typeId}/dossiers-depot`);
  }

  trashed(page = 0, size = 10, search = '', sortBy = '', sortDir = 'desc'): Observable<PageResult<TypeDocument>> {
    return this.http.get<PageResult<TypeDocument>>(`${this.url}/trashed`, { params: this.params(page, size, search, sortBy, sortDir) });
  }

  /** Le tri n'est transmis que s'il est demandé : sinon le serveur applique son
   *  ordre par défaut (le plus récent d'abord) plutôt qu'un tri vide. */
  private params(page: number, size: number, search: string, sortBy: string, sortDir: string) {
    const p: Record<string, string | number> = { page, size, search };
    if (sortBy) { p['sortBy'] = sortBy; p['sortDir'] = sortDir; }
    return p;
  }

  get(id: string): Observable<TypeDocument> {
    return this.http.get<TypeDocument>(`${this.url}/${id}`);
  }

  create(body: TypeDocumentRequest): Observable<TypeDocument> {
    return this.http.post<TypeDocument>(this.url, body);
  }

  update(id: string, body: TypeDocumentRequest): Observable<TypeDocument> {
    return this.http.put<TypeDocument>(`${this.url}/${id}`, body);
  }

  delete(id: string): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`);
  }

  restore(id: string): Observable<void> {
    return this.http.patch<void>(`${this.url}/${id}/restore`, {});
  }

  multipleDelete(ids: string[]): Observable<void> {
    return this.http.delete<void>(`${this.url}/multiple-delete`, { body: { ids } });
  }

  multipleRestore(ids: string[]): Observable<void> {
    return this.http.patch<void>(`${this.url}/multiple-restore`, { ids });
  }

  /** Active ou désactive un type (§12.7) : un type désactivé n'accepte plus de dépôt. */
  activer(id: string, actif: boolean): Observable<TypeDocument> {
    return this.http.patch<TypeDocument>(`${this.url}/${id}/actif`, {}, { params: { actif } });
  }

  /** Lance la re-typologisation d'un lot (202, traitement de fond). */
  lancerRetypage(demande: DemandeRetypage): Observable<JobRetypage> {
    return this.http.post<JobRetypage>(`${this.url}/retypages`, demande);
  }

  /** Les derniers travaux de re-typologisation, du plus récent au plus ancien. */
  retypages(): Observable<JobRetypage[]> {
    return this.http.get<JobRetypage[]>(`${this.url}/retypages`);
  }

  retypage(id: string): Observable<JobRetypage> {
    return this.http.get<JobRetypage>(`${this.url}/retypages/${id}`);
  }
}
