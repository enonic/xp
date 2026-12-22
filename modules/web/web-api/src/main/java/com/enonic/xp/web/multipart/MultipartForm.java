package com.enonic.xp.web.multipart;

/**
 * The items of a {@code multipart/form-data} request body, in the order they were sent.
 */
public interface MultipartForm
    extends Iterable<MultipartItem>
{
    /**
     * Returns a form that has no items.
     *
     * @return an empty form
     */
    static MultipartForm empty()
    {
        return EmptyMultipartForm.INSTANCE;
    }

    /**
     * Tells if the form has no items.
     *
     * @return true if the form has no items
     */
    boolean isEmpty();

    /**
     * Returns the number of items in the form.
     *
     * @return the number of items
     */
    int getSize();

    /**
     * Returns the first item with the given name.
     *
     * @param name the item name
     * @return the item, or null if the form has no item with that name
     */
    MultipartItem get( String name );

    /**
     * Returns one of the items that share the given name.
     *
     * @param name  the item name
     * @param index the zero-based position among the items with that name
     * @return the item, or null if the form has no such item
     */
    MultipartItem get( String name, int index );

    /**
     * Returns the content of the first item with the given name as text.
     *
     * @param name the item name
     * @return the text, or null if the form has no item with that name
     */
    String getAsString( String name );

    /**
     * Deletes the stored content of the items.
     *
     * @deprecated The stored content of a form is deleted when its request completes.
     */
    @Deprecated
    void delete();
}
