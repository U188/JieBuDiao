package com.iduanju.jiebudiao.ui.preview

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.ui.category.CategorySectionHead
import com.iduanju.jiebudiao.ui.category.PosterCell
import com.iduanju.jiebudiao.ui.category.RankChipRow
import com.iduanju.jiebudiao.ui.category.RankRow
import com.iduanju.jiebudiao.ui.components.DSNavBar
import com.iduanju.jiebudiao.ui.components.GlassIconButton
import com.iduanju.jiebudiao.ui.components.GlassProgressBar
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.MoreLink
import com.iduanju.jiebudiao.ui.components.SectionHeader2
import com.iduanju.jiebudiao.ui.components.RoundIconButton
import com.iduanju.jiebudiao.ui.components.SegmentedTabs
import com.iduanju.jiebudiao.ui.components.UnderlineTabs
import com.iduanju.jiebudiao.ui.components.YMTabGlyph
import com.iduanju.jiebudiao.ui.components.YMTabIcon
import com.iduanju.jiebudiao.ui.components.dockLabel
import com.iduanju.jiebudiao.ui.components.dockRimBrush
import com.iduanju.jiebudiao.ui.components.dockVeil
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.rememberGlassBackdrop
import com.iduanju.jiebudiao.ui.components.ymControlSurface
import com.iduanju.jiebudiao.ui.components.ymDockSurface
import com.iduanju.jiebudiao.ui.detail.DetailHero
import com.iduanju.jiebudiao.ui.detail.EpisodePickerState
import com.iduanju.jiebudiao.ui.detail.EpisodeSection
import com.iduanju.jiebudiao.ui.detail.Intro
import com.iduanju.jiebudiao.ui.detail.MagazineEpisodeRows
import com.iduanju.jiebudiao.ui.detail.PrimaryPlayButton
import com.iduanju.jiebudiao.ui.detail.ShareButton
import com.iduanju.jiebudiao.ui.home.HomeTopBarPreviewState
import com.iduanju.jiebudiao.ui.home.PosterHero
import com.iduanju.jiebudiao.ui.profile.CatalogRow
import com.iduanju.jiebudiao.ui.profile.CatalogSection
import com.iduanju.jiebudiao.ui.profile.ProfileMasthead
import com.iduanju.jiebudiao.ui.player.PlaybackClock
import com.iduanju.jiebudiao.ui.player.PlayerTimeBar
import com.iduanju.jiebudiao.ui.player.PortraitDockRow
import com.iduanju.jiebudiao.ui.player.SeekPreviewState
import com.iduanju.jiebudiao.ui.search.SearchLandingContent
import com.iduanju.jiebudiao.ui.search.SearchScopeEntry
import com.iduanju.jiebudiao.ui.search.SearchScopeSection
import com.iduanju.jiebudiao.ui.search.SearchTopBarRow
import com.iduanju.jiebudiao.ui.theme.IdjDarkColors
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

/**
 * Six-page Editorial (dark) / Porcelain (light) screenshot previews, debug
 * source set only. Sample data uses real field shapes only: [HGSeries] has
 * no rating (figures are heat / episode counts), the profile page has
 * no membership and no local-library count card (deleted in production;
 * counts live in the catalog rows' trailing figures), and nothing here
 * reads IdjApp.instance — every page section is the real production
 * composable (the reference home header + sticky category strip via
 * HomeTopBarPreviewState, PosterHero in its production home compact
 * tier with an injected zero resume fraction and the BoardShelf
 * two-column compact landscape-card rows,
 * CategoryScreen's tabs/chips/section head, ProfileScreen's masthead /
 * catalog rows, SearchScreen's SearchTopBarRow (sample
 * scopeSections injected), DetailScreen's DSNavBar overlay and
 * DetailBody's share button / tag + actor rows / episode rows); only sample
 * data, the page scaffolding, RootScreen's gesture-driven dock
 * (PreviewDock, resting geometry) and ProfileScreen's private
 * continue/favourites shelves (geometry mirrored: 112x150 continue
 * covers, two-column 1.55 landscape favourite cards) are local. Do not hand-replicate a
 * production section here: a replica drifts silently and the screenshot
 * stops being acceptance evidence for the device page. Covers are tiny embedded tonal sample posters so
 * the offscreen render needs no network.
 *
 * Render: ./gradlew :app:testDebugUnitTest --tests "*HomeTopBarPreviewScreenshotTest*" -Pidj.python=false
 * Output: workspace/your_files/editorial-{home,category,detail,search,profile,player}-{dark,light}.png
 */
private val sampleCovers = listOf(
    "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAkGBwgHBgkIBwgKCgkLDRYPDQwMDRsUFRAWIB0iIiAdH" +
        "x8kKDQsJCYxJx8fLT0tMTU3Ojo6Iys/RD84QzQ5Ojf/2wBDAQoKCg0MDRoPDxo3JR8lNzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3N" +
        "zc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzf/wAARCADwALQDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcIC" +
        "QoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0N" +
        "TY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDx" +
        "MXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAA" +
        "gECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNER" +
        "UZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0" +
        "tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDncUYpaK5DqExRilooATFGKWigBMUYpaKAExRilooATFGKW" +
        "igBMUYpaKAKGrxB7QvxlCD0/D/P0rExXTzoZIZEHVlIGfpXNYqkxDcUYp2KMVQDcUYp2KMUANxRinYoxQA3FFOxRQB1WKMUtFZjE" +
        "xRilooATFGKWigBMUYpaKAExRilooATFGKWigBMUYpaKAExXMyx+XK6ZztYjPriunrnbof6VN/vt/OmgIMUYp2KMVQDcUYp2KMUA" +
        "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",
    "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAkGBwgHBgkIBwgKCgkLDRYPDQwMDRsUFRAWIB0iIiAdH" +
        "x8kKDQsJCYxJx8fLT0tMTU3Ojo6Iys/RD84QzQ5Ojf/2wBDAQoKCg0MDRoPDxo3JR8lNzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3N" +
        "zc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzf/wAARCADwALQDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcIC" +
        "QoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0N" +
        "TY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDx" +
        "MXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAA" +
        "gECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNER" +
        "UZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0" +
        "tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDjqKdRXObDaKdRQA2inUUANop1FADaKdRQA2inUUANop1FA" +
        "FHVow9qX4yhB6fhWLiulmQyQyIMZZSBn6VzdXFksTFGKWiqEJijFLRQAmKMUtFACYopaKAOoxRilorE0ExRilooATFGKWigBMUYp" +
        "aKAExRilooATFGKWigBMUYpaKAExXNyp5crpnO1iM+tdLXPXQ/0mb/fb+dXEUiHFGKXFGKokTFGKXFGKAExRilxRigBMUUuKKAOn" +
        "op1FZGg2inUUANop1FADaKdRQA2nxRPNIscSlnY4AFJXSaBaCG289gfMlHcYwP/AK/X8qTdkCVyG10BFAa6kLNn7qcD8+p/SrUmi" +
        "2LIVWJkJ/iVzkfnWjRWXMy7I5jUNGktkaWFvMiHJGPmUf1+tZdd3XK61Zi1uz5YPlyDcOMAc8gf571cZX0ZLRnVz11/x8zf77fzr" +
        "o65okkkk5J6k1rEhjaKWirEJRS0UAJRS0UAJRS0UAdNRTsUYrE0G0U7FGKAG0U7FGKAG0U7FGKAG128aLGiogwqgAD0AriTwCScA" +
        "d6660vUubSKZCG3LzjgZ6H9aiY4lqioDKx9BSeY/r+lZllisjxIim1ifHzCTAPsQc/yFaImPcA1j+IruNvJtVYbj85UjnuB/Wqje" +
        "4nsc9eMEtZSc/dxx78Vg4rW1aTEaRA8scnnt/n+VZeK6I7GTG4oxTsUYqhDcUYp2KMUANxRinYoxQA3FFOxRQB0tFLijFZFiUUuK" +
        "MUAJRS4oxQAlMlkWJC7nA/nUmKyrycyyFQfkU8e/vQkJ6DLi4ec/Nwo6AVr+HNWW1Y21y5ELH5GJ4Q/4H/PU1h0VTSasSnZno9Fc" +
        "LZapeWQCwTHywc7G5X/AOt+FXJPEl86FVEMZP8AEqnI/MkVl7NmnOjqLy7hsrdpp2wo6AdWPoPeuFv7uS9unnlJ+Y/KpOdo7Cm3F" +
        "xLcyGSeRpHPdj09h6Cq1w+yM46ngVpGNiJSuRzXLSzfvDkAbQaMVVqxC+4YPUVpYSHYoxTsUYpANxRinYoxQA3FGKdijFADcUU7F" +
        "FAHSUUuKMVkaCUUuKMUAJRS4oxQBBeSeVbsQcMeBWRWhqhIWNexJNZ9XHYhhRRRTEFFFFACHgZPSqM0hkfPOOwqW5lDfIvTufWq9" +
        "NIQU6Ntrg9u9NopgXcUYoTJRSe4pcVJQmKMUuKMUAJijFLijFACYopcUUAdJijFRwzxzD922T3B6ipKzLDFGKKKADFGKKKAM/Vf+" +
        "WX4/wBKoVoar/yy/H+lUKtbEPcSilpruqDLHFMQtVbibdlEPHc+tJLOz8LkL/OoaaQCUUtFMQlFLRQBcjH7tfoKdiiMfu1+gpcVJ" +
        "YmKMUuKMUgExRilxRigBMUUuKKAHDIIIJBHQirkN/IgxIPMHbJwaqUUhmvHewPj59pPZhj/AOtVhSrDKkEHuDWBRSsO50FFYfnzf" +
        "89ZP++jR583/PWT/vo0WC5c1XgRE+/9KzGmjX+IH6c1HeEkqSck5yTVarS0Ie5O9yx4QY9zUBJJySSfeiimISilooASilooASilo" +
        "oAux/6tfoKdSR/6tfoKdUliUUtFACUUtFACUUtFABRS0UgEopaKAEopaKAK13/B+NV6sXf8H41Xq1sS9wooooEFFFFABRRRQAUUU" +
        "UAXo/8AVr9BTqbH/q1+gp9SWJRS0UgEopaKAEopaKACikooGLRSUUALRSUUAV7z+D8arVZvP4PxqtVrYh7hRRRQIKKKKACiiigAo" +
        "oooA0I/9Wn0FOpkf+rT6CnVBYtFJRQMWikooAWikooAKKKKACiiigAooooAr3f8H41WqxefwfjVerWxD3CiiigQUUUUAFFFFABRR" +
        "RQBfj/1a/QU6mxf6tP90U6oLCiiigYUUUUAFFFFABRSUUALRSUUALRSUUAV7z+D8arVZvP4PxqtVrYh7hRRRQIKKKKACiiigAooo" +
        "oAvx/6tPoKfTI/9Wv0FOqCxaKSigYtFJRQAtFJRQAlFFFABRRRQAUUUUAV7z+D8arVYu/4PxqvVrYh7hRRRQIKKKKACiiigAoooo" +
        "Avx/wCrX6CnU2P/AFa/QU6oLCiiigYUUUUAFFFFACUU3NGaBDqKbmjNADqKbmjNAEd0Mx59DVSr5wQQehqk67WKntVIljaKKKYgo" +
        "oooAKKKKAClUbiAO5xSVPbLklz24FAItDgYFFNzRmoLHUU3NGaAHUU3NGaAHUU3NFACUUlFMBaKSigBaKSigBajmj3rkY3Cn0UAU" +
        "unWirUkav16+tQPE69Bke1VchoZRSUUwFooAJ6DP0qVICeX49hSAZGhdsD8TVwAKMAYApAAowOBRSbKSsLRSUUhi0UlFAC0UlFAC" +
        "0UlFAH/2Q==",
    "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAkGBwgHBgkIBwgKCgkLDRYPDQwMDRsUFRAWIB0iIiAdH" +
        "x8kKDQsJCYxJx8fLT0tMTU3Ojo6Iys/RD84QzQ5Ojf/2wBDAQoKCg0MDRoPDxo3JR8lNzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3N" +
        "zc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzf/wAARCADwALQDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcIC" +
        "QoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0N" +
        "TY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDx" +
        "MXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAA" +
        "gECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNER" +
        "UZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0" +
        "tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDJxRinYoxWB1DcUYp2KMUANxRinYoxQA3FGKdijFADcUYp2" +
        "KMUANxRinYoxQA3FGKdijFAGdrUQezL8ZjII49eMf59KwMV1txGZIJI1xlkIGfcVymKQ0NxRinYoxQMbijFOxRigBuKMU7FGKAG4" +
        "op2KKAOwop2KMUEjaKdijFADaKdijFADaKdijFADaKdijFADaKdijFADaKdijFADa5WaPypnjznaxXPriusxXMXg/0uf/ro386TK" +
        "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",
    "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAkGBwgHBgkIBwgKCgkLDRYPDQwMDRsUFRAWIB0iIiAdH" +
        "x8kKDQsJCYxJx8fLT0tMTU3Ojo6Iys/RD84QzQ5Ojf/2wBDAQoKCg0MDRoPDxo3JR8lNzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3N" +
        "zc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzc3Nzf/wAARCADwALQDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcIC" +
        "QoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0N" +
        "TY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDx" +
        "MXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAA" +
        "gECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNER" +
        "UZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0" +
        "tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDnqKXFGKzNBKKXFGKAEopcUYoASilxRigBKKXFGKAEopcUY" +
        "oASilxRigDO1qIPZF+MxsCOPXjH6/pXP111xGZIJI1xlkIGfcVyeKBjaKdijFMBtFOxRigBtFOxRigBtFOxRQB2GKMU7FGKkBuKM" +
        "U7FGKAG4oxTsUYoAbijFOxRigBuKMU7FGKAG4oxTsUYoAbijFOxRigBuK5SaPypnjznYxXPriutxXLXg/0uf/ro386AIMUYp2KMU" +
        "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" +
        "AH/2Q=="
)

private fun sample(
    id: Int, title: String, tags: List<String>, eps: Int, heat: Long,
    subtitle: String? = null,
) = HGSeries(
    seriesId = "preview-$id", title = title, cover = sampleCovers[id % sampleCovers.size],
    subtitle = subtitle,
    episodeCount = eps, playCount = heat, tags = tags, rank = id,
)

private val samples = listOf(
    // Hero sample carries a tagline subtitle (reference: — 她偏要逃，
    // 他偏不放 —) so the in-image subtitle line is exercised offscreen;
    // production renders it only from a real source subtitle.
    sample(1, "卿卿误我", listOf("古装", "虐恋"), 48, 1_286_000, subtitle = "她偏要逃，他偏不放"),
    sample(2, "她在豪门当保姆", listOf("都市", "逆袭"), 72, 682_000),
    sample(3, "权倾后宫", listOf("古装", "宫斗"), 80, 527_000),
    sample(4, "星光不及你", listOf("现代", "甜宠"), 60, 419_000),
    sample(5, "无声的证词", listOf("悬疑", "刑侦"), 36, 358_000),
    sample(6, "重生之她杀疯了", listOf("逆袭", "复仇"), 72, 301_000),
    sample(7, "离婚当天我成了首富", listOf("都市", "逆袭"), 60, 264_000),
    sample(8, "错嫁东宫", listOf("古装", "权谋"), 54, 198_000),
    sample(9, "海棠未眠", listOf("年代", "民国情感"), 24, 176_000),
)

private val sampleDetail = HGSeriesDetail(
    seriesId = "preview-9", title = "海棠未眠", cover = sampleCovers[1],
    desc = "1932年，江南雨季。没落船商之女苏晚棠与留洋归来的沈聿白重逢于海棠书局。一封未寄出的信，一场被命运改写的婚约，让两人在动荡的旧城里，重新学着相爱。",
    author = "海棠工作室", actors = listOf("林晚舟", "沈聿白", "苏蔓"),
    totalEps = 24, episodes = (1..24).map { HGEpisode(ep = it, vid = "preview-ep-$it", duration = 92) },
    tags = listOf("民国", "久别重逢", "先婚后爱", "HE 圆满"),
    favoriteCount = 128_000, rating = 9.6, ratingCount = "12.8万", hotText = "128.6万",
    source = "红果短剧",
)

/**
 * Non-device badge overlaid on every preview render (all six pages,
 * dark + light) so a screenshot can never be mistaken for a device
 * capture. Bottom-end, lifted above the 64dp dock + 6dp inset on the
 * pages that have one; small and translucent so it does not cover the
 * subject. Preview-only: this file is in the debug source set.
 */
@Composable
private fun OffscreenRenderBadge(modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Box(
        modifier
            .clip(CircleShape)
            .background(c.bg.copy(alpha = 0.82f))
            .border(0.5.dp, c.hairline, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            "Robolectric 离屏渲染·非真机",
            color = c.text.copy(alpha = 0.78f),
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            maxLines = 1,
        )
    }
}

/** Internal so the Robolectric screenshot test can render every page. */
@Composable
internal fun EditorialPagePreview(page: String, dark: Boolean) {
    IdjTheme(dark = dark) {
        val c = IdjThemeColors
        Box(Modifier.fillMaxSize().background(c.bg)) {
            when (page) {
                "category" -> CategoryPreview()
                "detail" -> DetailPreview()
                "search" -> SearchPreview()
                "profile" -> ProfilePreview()
                "player" -> PlayerPreview()
                else -> HomePreview(dark)
            }
            OffscreenRenderBadge(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 76.dp),
            )
        }
    }
}

/** Floating glass dock replica (RootScreen's SwipeableGlassTabBar is private
 *  and gesture-driven; resting geometry/colours match production: 60dp
 *  pill capped at 420dp wide, 20dp side inset, 3dp inner padding, 54dp
 *  slots of 28dp icon well + 12.5sp/17.5dp label (no font padding, as
 *  production; lineHeight matches the ~17.5dp offscreen measurement)
 *  with the 4dp dot overlaid in the slot's bottom slack (28 + 17.5 =
 *  45.5dp centred in 54dp, dot takes no column height, never clipped),
 *  selected slot = solid neutral circle behind the glyph (ink on
 *  light / ivory on dark, glyph tinted bg, scaled 19dp -> 22.5dp
 *  visual) + neutral bold label and NO dot (home gold is reserved
 *  for exactly two instances: masthead wave + hero heat, as
 *  RootScreen),
 *  veil from dockVeil() — the production single source, not a local
 *  literal (frosted-readable; at veil 0.55 sharp board text still read
 *  through and collided with labels),
 *  translucent frosted档 — the flat fallback fill is pinned to the live
 *  AGSL tint alpha (~0.65 in both modes: veil 0.9 x 0.72 = 0.648, the
 *  veil term dominates the strength term at every strength setting), so
 *  the offscreen render verifies device translucency / sheen /
 *  proportions; only the AGSL blur/refraction itself needs the device.
 *  The 1dp rim is dockRimBrush(c.dark) — the same gradient highlight
 *  stroke RootScreen draws (bright top edge dissolving downward), not a
 *  uniform outline — and the unselected label colour is dockLabel(),
 *  so veil / rim / label all read from the Glass.kt single source and
 *  the offscreen dock cannot drift from production). */
@Composable
private fun PreviewDock(selected: Int, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val items = listOf(
        "首页" to YMTabGlyph.HOME, "TVBox" to YMTabGlyph.TVBOX,
        "音乐" to YMTabGlyph.MUSIC, "我的" to YMTabGlyph.PROFILE,
    )
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        // Production layering: the glass surface is its own layer and the
        // icon/label row sits unclipped on top of it, so the selected
        // dot under the label is never cut by the pill's clip.
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(60.dp)) {
            Box(
                Modifier.fillMaxSize()
                    .ymDockSurface(CircleShape, shadowElevation = 20.dp, veil = dockVeil(), translucent = true)
                    // Same gradient highlight rim as RootScreen's
                    // production dock (dockRimBrush single source):
                    // top edge catches light, dissolving downward —
                    // a uniform outline read harder/solider offscreen
                    // than the device pill.
                    .border(1.dp, dockRimBrush(c.dark), CircleShape),
            )
            Row(
                Modifier.fillMaxSize().padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            items.forEachIndexed { i, (label, glyph) ->
                val on = i == selected
                Box(
                    Modifier.weight(1f).height(54.dp)
                        .pressClick(0.97f, label = label) {},
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (on) {
                                Box(
                                    Modifier.fillMaxSize().clip(CircleShape)
                                        .background(c.text),
                                )
                            }
                            // Icons are authored at 19dp (shared with the
                            // rail); production scales to the dock's 23dp
                            // visual size and tints the selected glyph
                            // bg so it reads on the neutral circle.
                            Box(
                                Modifier.graphicsLayer {
                                    scaleX = 22.5f / 19f
                                    scaleY = 22.5f / 19f
                                    colorFilter = if (on) ColorFilter.tint(c.bg) else null
                                },
                            ) { YMTabIcon(glyph, size = 19.dp, active = on) }
                        }
                        Text(
                            label, color = if (on) c.text else dockLabel(),
                            fontSize = 12.5.sp, lineHeight = 17.5.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            // No font padding, matching production
                            // RootScreen: lineHeight 17.5sp matches the
                            // ~17.5dp offscreen measurement, so 28 + 17.5
                            // = 45.5dp centred in the 54dp slot with the
                            // dot overlaid in the bottom slack.
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                        )
                    }
                }
            }
            }
        }
    }
}

/**
 * One production BoardShelf at rest, at production's home height
 * budget: 10dp top + 30dp compact editorialPlain section head (small
 * serif title + tracked English under it, no hairline, 查看全部 pinned
 * right) + 6dp gap over two rows of two editorialHome compact
 * landscape PosterCells (1.72 cover, in-image tag label,
 * 分类 · 集数 left, real heat figure large neutral-ink at the right) with
 * 10dp column gaps and an 8dp row gap, on the shared editorial
 * margin line — the same
 * 46dp section segment + two compact card rows BoardShelf lays out,
 * so the Column-stacked home preview neither overlaps nor leaves
 * gaps production does not have. Sample series carry real
 * episodeCount / playCount / tags so the tag label and the gold
 * figure render exactly as production derives them.
 */
@Composable
private fun PreviewBoardShelf(title: String, english: String, items: List<HGSeries>, margin: Dp) {
    // Production BoardShelf rhythm: EditorialSectionGap 40dp from the
    // previous block (hero for the first shelf) to the 1dp section-head
    // hairline, 14dp padding-top to the head, 6dp to the cards.
    Column(Modifier.padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.padding(horizontal = margin).fillMaxWidth().height(1.dp).background(IdjThemeColors.hairline))
        SectionHeader2(title, english, inset = margin, editorialPlain = true, compact = true, modifier = Modifier.padding(top = 8.dp)) {
            MoreLink("查看全部", compact = true) {}
        }
        Column(
            Modifier.padding(horizontal = margin),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.chunked(2).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { s ->
                        PosterCell(
                            s, rank = null,
                            // homeShelfMeta shape; the editorialHome
                            // variant derives its left line (tags +
                            // episode count) from the series itself.
                            subtitle = "${s.tags.first()} · ${s.episodeCount} 集",
                            onOpen = {}, modifier = Modifier.weight(1f),
                            editorialHome = true, compact = true,
                        )
                    }
                    repeat(2 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun HomePreview(dark: Boolean) {
    // Production editorial margin line: LayoutMetrics.pagePadding at
    // Compact width = 22dp (HomeFeedViews' editorialMargin); hero,
    // section heads, shelves and the category text tabs all sit on it.
    val margin = 22.dp
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Header (93.5dp: big bold serif title with the 4K/直播 side
            // small titles baseline-aligned beside it, single
            // hand-drawn gold line tight under the title, kicker,
            // search/filter icons) and the 48dp serif category
            // text-tab strip come from HomeTopBarPreviewState above,
            // expanded — production's 93.5 + 48 reserve, no extra gap.
            HomeTopBarPreviewState(progress = 0f, dark = dark, showSampleCaption = false)
            // Production PosterHero in the home compact tier FeedHero
            // uses (168dp image + 68dp info strip at Compact width:
            // small NO. 01 + 本周主推, episode pill, title pressed on
            // the image scrim dissolving into the paper info strip
            // below, 01 / 05 page number); resume fraction injected
            // so nothing reads IdjApp.instance offscreen. Height
            // budget: 93.5 header + 48 strip + 236 compact hero + 46
            // section segment + two compact card rows fits above the
            // dock at 390x844, as on device.
            PosterHero(
                board = "热播榜", picks = samples.take(5), onOpen = {},
                horizontalPadding = margin, resumeFraction = { 0f }, autoAdvance = false,
                compact = true,
            )
            // BoardShelves in production order/voice (boardEnglish):
            // 今日上新 -> NEW TODAY, 人气榜 -> TRENDING. The first shelf
            // skips the hero picks exactly as BoardShelf(first = true)
            // does; the second board sits below the fold on a phone,
            // as on device.
            PreviewBoardShelf("今日上新", "NEW TODAY", samples.drop(5).take(4), margin)
            PreviewBoardShelf("人气榜", "TRENDING", samples.take(4), margin)
        }
        PreviewDock(selected = 0, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
    }
}

@Composable
private fun CategoryPreview() {
    // Production CategoryScreen rank mode at rest: 48dp top row
    // (UnderlineTabs 榜单/筛选找片 left, search RoundIconButton right),
    // SegmentedTabs genre groups, RankChipRow categories (selected chip
    // paints its own gold capsule — production's resident title overlay
    // is absent here), then the grid's 榜单 head + top-3 PosterCells +
    // RankRows at grid padding/gaps. No masthead: production has none.
    // Rank mode's top-3 keep the explicit 3:4 portrait cover in
    // production; the two-column 1.55 landscape cards are the filter
    // results grid (and home/search/library grids), not this shelf.
    val groups = listOf("热播", "新剧", "完结")
    val subs = listOf("全部", "都市", "古装", "穿越", "悬疑")
        .mapIndexed { i, name -> CMSCategory(id = "preview-cat-$i", name = name, isRank = true) }
    Column(Modifier.fillMaxSize().padding(top = 54.dp)) {
        Box(Modifier.fillMaxWidth().height(48.dp).padding(top = 4.dp)) {
            Box(Modifier.align(Alignment.CenterStart).padding(start = 20.dp)) {
                UnderlineTabs(listOf(false, true), false, { if (it) "筛选找片" else "榜单" }, small = true, onSelect = {})
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)) {
                RoundIconButton(Icons.Rounded.Search, "搜索", size = 36.dp) {}
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            SegmentedTabs(groups, groups.first(), { it }, {}, Modifier.padding(top = 12.dp), compact = true)
            RankChipRow(
                subs, subs.first(), { it.name }, {},
                onSelectedCenterChanged = { _, _ -> },
                modifier = Modifier.padding(top = 8.dp), showSelected = true,
            )
            Spacer(Modifier.height(10.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            CategorySectionHead("榜单", "THE CHART", Modifier.padding(top = 18.dp, bottom = 14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                samples.take(3).forEachIndexed { i, s ->
                    Box(Modifier.weight(1f)) { PosterCell(s, rank = i + 1, onOpen = {}, coverAspect = 3f / 4f) }
                }
            }
            samples.drop(3).take(3).forEachIndexed { i, s ->
                Column(Modifier.padding(top = if (i == 0) 12.dp else 0.dp)) {
                    if (i > 0) Hairline()
                    RankRow(s, rank = i + 4) {}
                }
            }
        }
    }
}

@Composable
private fun DetailPreview() {
    val c = IdjThemeColors
    val d = sampleDetail
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DetailHero(d = d, sid = d.seriesId)
            // DetailBody action row: play + Heart (unfavourited surface;
            // Heart itself reads IdjApp.instance.library, so only its
            // resting geometry is mirrored) + production ShareButton.
            Row(
                Modifier.padding(horizontal = 20.dp).padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryPlayButton("立即播放 · 第1集起", resumeFraction = 0f, enabled = true, modifier = Modifier.weight(1f), height = 54.dp) {}
                Box(
                    Modifier.size(54.dp).ymControlSurface(CircleShape, floating = false)
                        .pressClick(label = "收藏") {},
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.FavoriteBorder, null, tint = c.gold, modifier = Modifier.size(22.dp))
                }
                ShareButton(d.title, 54.dp)
            }
            // DetailBody tag row + actor chips (cast empty, actors
            // non-empty: production always shows the 主演 row).
            LazyRow(
                Modifier.padding(top = 16.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(d.tags.distinct(), key = { it }) { t ->
                    Box(
                        Modifier.height(28.dp).clip(CircleShape).border(0.8.dp, c.accentLine, CircleShape)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t, color = c.gold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            LazyRow(
                Modifier.padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item { Text("主演", color = c.secondary, fontFamily = FontFamily.Serif, fontSize = 13.sp) }
                items(d.actors.distinct(), key = { it }) { actorName ->
                    Box(
                        Modifier.height(30.dp).clip(CircleShape).border(0.8.dp, c.accentLine, CircleShape)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(actorName, color = c.text, fontFamily = FontFamily.Serif, fontSize = 12.5.sp, maxLines = 1)
                    }
                }
            }
            Intro(d.desc)
            EpisodeSection(
                d = d, sid = d.seriesId,
                resume = WatchProgress(d.seriesId, d.title, d.cover, 0, 1, 0.0, 92.0, 0L),
                eps = d.episodes, lineIndex = 0, onLine = {},
                picker = remember { EpisodePickerState() },
                onPlay = { _, _ -> }, onOpenAllEpisodes = {}, inset = 20.dp, epCols = 6,
            )
        }
        // Production pinned header at rest (collapseProgress 0, title
        // alpha 0): DSNavBar with only the glass back button — no
        // share/more icons. 48dp stands in for statusBarsPadding.
        DSNavBar(
            d.title,
            Modifier.align(Alignment.TopCenter).padding(top = 48.dp, bottom = 6.dp),
            titleAlpha = 0f,
            leading = {
                GlassIconButton(
                    Icons.AutoMirrored.Rounded.ArrowBackIos, "返回",
                    backdrop = null, size = 36.dp, iconSize = 18.dp,
                    dark = true, fallbackAlpha = 0.34f, onClick = {},
                )
            },
        )
    }
}

@Composable
private fun SearchPreview() {
    val c = IdjThemeColors
    // Production SearchScreen at rest: landing content under the
    // floating header (gradient scrim + SearchTopBarRow with the
    // in-capsule scope button, no 取消), sample scopeSections shaped
    // exactly as SearchScreen builds them. topBarH = 6 + 46 + 6.
    val sampleSourceCount = 96
    val scopeSections = listOf(
        SearchScopeSection(
            "内置分类",
            listOf(
                SearchScopeEntry("__all__", Icons.Rounded.Layers, "全站并发", sampleSourceCount, selected = true),
                SearchScopeEntry("folder:type:shortdrama", Icons.Outlined.Bolt, "短剧", 61),
                SearchScopeEntry("folder:type:live", Icons.Outlined.LiveTv, "直播", 18),
            ),
        ),
        SearchScopeSection(
            "指定片源",
            listOf(
                SearchScopeEntry("__picker__", Icons.Outlined.Apps, "指定片源", sampleSourceCount, opensPicker = true),
            ),
        ),
    )
    Box(Modifier.fillMaxSize().padding(top = 54.dp)) {
        SearchLandingContent(
            history = listOf("海棠未眠", "权倾后宫", "逆袭"),
            editing = false, onEditToggle = {}, onClearHistory = {}, onRemoveHistory = {},
            hot = samples, hotErr = null, seed = 1, onRefreshSeed = {}, onRetryHot = {},
            topPadding = 58.dp, bottomPadding = 24.dp, onPick = {}, onOpenDetail = {},
        )
        Box(
            Modifier.fillMaxWidth().height(72.dp).background(
                Brush.verticalGradient(
                    0f to c.bg.copy(alpha = 0.96f),
                    0.72f to c.bg.copy(alpha = 0.80f),
                    1f to c.bg.copy(alpha = 0f),
                ),
            ),
        )
        SearchTopBarRow(
            cancelRevealed = remember { MutableTransitionState(false).apply { targetState = true } },
            reduceMotion = false,
            backdrop = rememberGlassBackdrop(c.bg),
            focusRequester = remember { FocusRequester() },
            query = "",
            sourceCount = sampleSourceCount,
            currentSourceLabel = "全站并发",
            scopeOpen = false,
            scopeSections = scopeSections,
            onScopeToggle = {},
            onScopePick = {},
            onQueryChange = {},
            onClearQuery = {},
            onSubmit = {},
        )
    }
}

/** Sample continue-watching records (resume labels are the real sample fields). */
private val sampleWatching = listOf(
    WatchProgress(sampleDetail.seriesId, sampleDetail.title, sampleDetail.cover, 2, 3, 41.0, 92.0, 0L),
    WatchProgress(samples[0].seriesId, samples[0].title, samples[0].cover, 11, 12, 63.0, 92.0, 0L),
    WatchProgress(samples[4].seriesId, samples[4].title, samples[4].cover, 7, 8, 18.0, 92.0, 0L),
    WatchProgress(samples[1].seriesId, samples[1].title, samples[1].cover, 30, 31, 80.0, 92.0, 0L),
)

/**
 * ProfileScreen compact layout's continue-watching shelf. ContinueShelf /
 * ContinueCover are private to ProfileScreen, so their geometry is mirrored
 * here (112x150 covers, resume label + progress on the poster); the header
 * and progress bar are the production composables.
 */
@Composable
private fun PreviewContinueShelf(list: List<WatchProgress>) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader2("继续观看", "CONTINUE") {
            Text(
                "全部", color = c.secondary, fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic, fontSize = 13.sp,
            )
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.seriesId }) { p ->
                Box(Modifier.width(112.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier.size(112.dp, 150.dp)
                                .clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb),
                        ) {
                            AsyncImage(p.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(
                                Modifier.matchParentSize().background(
                                    Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(0.7f)),
                                ),
                            )
                            Column(
                                Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    p.resumeLabel, color = Color.White, fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                GlassProgressBar({ p.fraction }, height = 3.dp, colors = IdjDarkColors)
                            }
                        }
                        Text(
                            p.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * ProfileScreen compact layout's favourites shelf (header + two-column
 * grid of the first 4). FavoriteShelfCell is private, so its geometry is
 * mirrored: 1.55 landscape cover, serif title, meta row with the real
 * sample watch state (resume label when the sample is in the watching
 * list, else 未观看 as production falls back). The favourited-date gold
 * figure is omitted rather than invented — samples carry no addedAt.
 */
@Composable
private fun PreviewFavoritesShelf() {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader2("我的收藏", "FAVORITES") {
            Text(
                "管理 · 全部 128", color = c.secondary, fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic, fontSize = 13.sp,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            samples.take(4).chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { f ->
                        Column(Modifier.weight(1f).pressClick(0.97f, label = f.title) {}) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1.55f)
                                    .clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb),
                            ) {
                                AsyncImage(f.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Text(
                                f.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Text(
                                sampleWatching.firstOrNull { it.seriesId == f.seriesId }?.resumeLabel ?: "未观看",
                                color = c.secondary, fontSize = 11.5.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ProfilePreview() {
    // Production ProfileScreen compact layout (LazyColumn, top 12,
    // 22dp section spacing) with its real masthead / catalog sections
    // and row membership; only the counts are sample data. No
    // local-library count card: production deleted it, the masthead is
    // followed straight by continue-watching. Sections below the fold
    // clip exactly as on device.
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(top = 54.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item("title") { ProfileMasthead("1.0.31-android", Modifier.padding(horizontal = 16.dp)) }
            item("watching") { PreviewContinueShelf(sampleWatching) }
            item("favorites") { PreviewFavoritesShelf() }
            item("library") {
                CatalogSection("片库", "LIBRARY") {
                    CatalogRow(1, "观看历史", "HISTORY", trailing = "36") {}
                    CatalogRow(2, "我的收藏", "FAVORITES", trailing = "128") {}
                }
            }
            item("content") {
                CatalogSection("内容", "CONTENT") {
                    CatalogRow(1, "漫画", "MANGA", trailing = "收藏 12") {}
                    CatalogRow(2, "小说", "NOVEL", sub = "TXT、阅读书源、搜索与发现") {}
                    CatalogRow(3, "听书", "AUDIOBOOK", sub = "有声书搜索、章节播放与断点续听", trailing = "4 源") {}
                    CatalogRow(4, "音乐与音源设置", "MUSIC", sub = "账号登录、音源优先级、个人 NAS 与缓存", trailing = "3 源") {}
                    CatalogRow(5, "下载管理", "DOWNLOADS", trailing = "暂未支持") {}
                }
            }
        }
        PreviewDock(selected = 3, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
    }
}

@Composable
private fun PlayerPreview() {
    val pc = IdjDarkColors
    val clock = remember {
        PlaybackClock().apply { pos = 42_000; dur = 92_000; buffered = 68_000 }
    }
    Column(Modifier.fillMaxSize()) {
        // The stage itself always renders on warm black with the dark
        // palette (IdjDarkColors); the page below follows the app theme.
        Box(
            Modifier.fillMaxWidth().aspectRatio(9f / 13f).background(pc.bg),
        ) {
            AsyncImage(sampleCovers[1], null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color(0xFF0D0B09).copy(0.45f),
                        0.3f to Color.Transparent,
                        0.72f to Color(0xFF0D0B09).copy(0.55f),
                        1f to Color(0xFF14120F).copy(0.96f),
                    ),
                ),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 48.dp, start = 16.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = pc.text, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    "海棠未眠", color = pc.text, fontFamily = FontFamily.Serif, fontSize = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Filled.FavoriteBorder, "收藏", tint = pc.text, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(18.dp))
                Icon(Icons.Filled.Share, "分享", tint = pc.text, modifier = Modifier.size(20.dp))
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(horizontal = 16.dp).padding(bottom = 12.dp),
            ) {
                Text(
                    "海棠未眠", color = pc.text, fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp, maxLines = 1,
                )
                Text(
                    "第3集 · 年代 · 民国情感", color = pc.text.copy(0.72f), fontSize = 12.5.sp,
                    maxLines = 1, modifier = Modifier.padding(top = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                PlayerTimeBar(clock, thick = false, preview = remember { SeekPreviewState() }, modifier = Modifier.fillMaxWidth()) {}
                Spacer(Modifier.height(6.dp))
                PortraitDockRow(
                    playing = true, epPillText = "第 3/24 集", episodesActive = false,
                    speedLabel = "1.0x", speedActive = false, danmakuCapable = true, danmakuOn = true,
                    enabled = true, canToggleOrientation = true,
                    onTogglePlay = {}, onEpisodes = {}, onSpeed = {}, onDanmaku = {}, onOrientation = {},
                )
            }
        }
        // Production EpisodeSection geometry: header top 24, two-row
        // MagazineEpisodeRows preview (6 cols, current = ep3) at top 10,
        // then the production Intro block.
        SectionHeader2(
            "选集", "Episodes · 共 ${sampleDetail.episodes.size} 集",
            inset = 16.dp, modifier = Modifier.padding(top = 24.dp),
        ) { MoreLink("全部选集") {} }
        MagazineEpisodeRows(
            episodes = sampleDetail.episodes, range = (0 until 12).toList(),
            columns = 6, current = 2, textual = false,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
        ) {}
        Intro(sampleDetail.desc, horizontalPadding = 16.dp)
    }
}

@Preview(name = "首页 Editorial", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun HomeDarkPreview() = EditorialPagePreview("home", dark = true)

@Preview(name = "首页 Porcelain", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun HomeLightPreview() = EditorialPagePreview("home", dark = false)

@Preview(name = "详情 Editorial", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun DetailDarkPreview() = EditorialPagePreview("detail", dark = true)

@Preview(name = "我的 Porcelain", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun ProfileLightPreview() = EditorialPagePreview("profile", dark = false)
