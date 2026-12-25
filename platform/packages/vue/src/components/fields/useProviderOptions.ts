import { onMounted, ref, watch } from 'vue';
import type { FieldOption, ResolvedField } from '@dynamia-tools/ui-core';
import { useDynamiaClient } from '../../composables/useDynamiaClient.js';

/** The providers of a provider picker field, asked to the server by the `className` its descriptor declares. */
export function useProviderOptions(field: () => ResolvedField) {
  const client = useDynamiaClient();
  const options = ref<FieldOption[]>([]);
  const loading = ref(false);
  const error = ref<string | null>(null);
  let sequence = 0;

  async function load() {
    const current = ++sequence;
    const { name, params } = field();
    const type = params?.['className'];
    options.value = [];
    error.value = null;
    if (!client || typeof type !== 'string') {
      error.value = 'Options are not available';
      return;
    }
    loading.value = true;
    try {
      const providers = await client.metadata.findProviders(type, name);
      if (current !== sequence) return;
      options.value = providers.map((p) => ({ value: p.id, label: p.name, ...(p.icon ? { icon: p.icon } : {}) }));
    } catch (e) {
      if (current === sequence) error.value = e instanceof Error ? e.message : String(e);
    } finally {
      if (current === sequence) loading.value = false;
    }
  }

  onMounted(load);
  watch(() => [field().name, field().params?.['className']], load);

  return { options, loading, error };
}
