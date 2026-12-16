export const LIBRARY_PAGE_SIZE = 12;

export function scriptLibraryPage(scripts, search, language, requestedPage) {
  const query = search.trim().toLowerCase();
  const matches = scripts.filter(script =>
    (language === 'all' || script.language === language) &&
    (!query || script.title.toLowerCase().includes(query)));
  const pages = Math.max(1, Math.ceil(matches.length / LIBRARY_PAGE_SIZE));
  const page = Math.min(pages, Math.max(1, requestedPage));
  const start = (page - 1) * LIBRARY_PAGE_SIZE;
  return { total: matches.length, pages, page, start, items: matches.slice(start, start + LIBRARY_PAGE_SIZE) };
}
