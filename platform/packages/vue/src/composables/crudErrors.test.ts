import { describe, expect, it } from 'vitest';
import type { ViewDescriptor } from '@dynamia-tools/sdk';
import { DynamiaApiError } from '@dynamia-tools/sdk';
import { VueCrudView } from '../views/VueCrudView.js';

const descriptor = { view: 'crud', beanClass: 'Book', fields: [], params: {} } as unknown as ViewDescriptor;

async function failed(): Promise<VueCrudView> {
  const view = new VueCrudView(descriptor);
  await view.initialize();
  view.errorMessage.value = 'Old error';
  return view;
}

describe('VueCrudView errors', () => {
  it('shows the message of the server without the class name of the error', async () => {
    const view = new VueCrudView(descriptor);
    await view.initialize();
    view.setSaver(async () => {
      throw new DynamiaApiError('The name is required', 422, '/api/books');
    });
    view.startCreate();

    await expect(view.save()).rejects.toThrow();

    expect(view.errorMessage.value).toBe('The name is required');
  });

  it.each([
    ['opening a new record', (view: VueCrudView) => view.startCreate()],
    ['opening a record', (view: VueCrudView) => view.startEdit({ id: 1 })],
    ['deleting', (view: VueCrudView) => view.delete({ id: 1 })],
    ['saving', (view: VueCrudView) => view.save()],
    ['loading the list again', (view: VueCrudView) => view.tableView!.load()],
  ])('forgets an earlier error when %s', async (_name, operation) => {
    const view = await failed();

    await operation(view);

    expect(view.errorMessage.value).toBeNull();
  });

  it('keeps an error raised after the list was loaded', async () => {
    const view = await failed();

    await view.tableView!.load();
    view.errorMessage.value = 'The reload failed';
    await Promise.resolve();

    expect(view.errorMessage.value).toBe('The reload failed');
  });
});
