/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.board;

import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.projekt.api.VorgangPaare;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import jakarta.faces.context.PartialViewContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3197: Der Dialog zeigt Karte 1, ein zweiter Tab hat inzwischen Karte 2 geöffnet. */
class BoardProjektBeanTest {

    private final VorgangPaare paare = mock(VorgangPaare.class);
    private final List<String> neuGezeichnet = new ArrayList<>();

    @Test
    @SuppressWarnings("unchecked")
    void einplanenTrifftNurDieGezeigteKarte() {
        ObjectProvider<VorgangPaare> anbieter = mock(ObjectProvider.class);
        when(anbieter.getIfAvailable()).thenReturn(paare);
        BoardProjektBean bean = new BoardProjektBean();
        ReflectionTestUtils.setField(bean, "paare", anbieter);
        bean.setProjektId(7L);

        klick("1", bean);
        verify(paare, never()).einplanen(anyLong(), any(), any());
        assertThat(neuGezeichnet).as("die fremde Karte erscheint nicht").containsExactly("bf:detailMeldung");

        klick("2", bean);
        verify(paare).einplanen(7L, "board", "2");
        assertThat(neuGezeichnet).containsExactly("bf:projektPaar");
    }

    private void klick(String gezeigt, BoardProjektBean bean) {
        neuGezeichnet.clear();
        neuGezeichnet.add("bf:projektPaar");
        FacesContext faces = mock(FacesContext.class);
        ExternalContext ext = mock(ExternalContext.class);
        PartialViewContext teil = mock(PartialViewContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, gezeigt));
        when(faces.getPartialViewContext()).thenReturn(teil);
        when(teil.getRenderIds()).thenReturn(neuGezeichnet);
        try (MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class)) {
            statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
            bean.einplanen(2L);
        }
    }
}
