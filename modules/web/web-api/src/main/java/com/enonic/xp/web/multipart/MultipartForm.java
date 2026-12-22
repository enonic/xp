package com.enonic.xp.web.multipart;

/**
 * Represents the items of a {@code multipart/form-data} request body. Iteration returns every item of the form.
 * Items with the same name keep the order in which they were received.
 */
public interface MultipartForm
    extends Iterable<MultipartItem>
{
    /**
     * Returns a form that contains no items.
     *
     * @return an empty form
     */
    static MultipartForm empty()
    {
        return EmptyMultipartForm.INSTANCE;
    }

    /**
     * Returns whether this form contains no items.
     *
     * @return {@code true} if this form contains no items
     */
    boolean isEmpty();

    /**
     * Returns the number of items in this form.
     *
     * @return the number of items
     */
    int getSize();

    /**
     * Returns the first item with the given name.
     *
     * @param name the item name
     * @return the item, or {@code null} if this form has no item with that name
     */
    MultipartItem get( String name );

    /**
     * Returns the item at the given index among the items with the given name.
     *
     * @param name  the item name
     * @param index the zero-based index among the items with that name
     * @return the item, or {@code null} if this form has no such item
     */
    MultipartItem get( String name, int index );

    /**
     * Returns the content of the first item with the given name as a string.
     *
     * @param name the item name
     * @return the content, or {@code null} if this form has no item with that name
     */
    String getAsString( String name );

    /**
     * Deletes the stored content of all items.
     *
     * @deprecated The stored content of a form is deleted automatically when its request completes.
     */
    @Deprecated
    void delete();
}
